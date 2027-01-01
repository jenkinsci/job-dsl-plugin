package javaposse.jobdsl.plugin;

import static hudson.model.Result.UNSTABLE;
import static hudson.model.View.createViewFromXML;
import static java.lang.String.format;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import com.cloudbees.hudson.plugins.folder.AbstractFolderProperty;
import com.cloudbees.hudson.plugins.folder.Folder;
import com.cloudbees.hudson.plugins.folder.properties.FolderCredentialsProvider.FolderCredentialsProperty;
import com.google.common.collect.Collections2;
import com.google.common.collect.Iterables;
import groovy.util.Node;
import groovy.util.XmlParser;
import hudson.FilePath;
import hudson.Plugin;
import hudson.XmlFile;
import hudson.model.AbstractItem;
import hudson.model.AbstractProject;
import hudson.model.BuildableItem;
import hudson.model.Cause;
import hudson.model.Item;
import hudson.model.ItemGroup;
import hudson.model.Items;
import hudson.model.Job;
import hudson.model.ModifiableViewGroup;
import hudson.model.Run;
import hudson.model.TopLevelItem;
import hudson.model.View;
import hudson.model.ViewGroup;
import hudson.security.AccessControlled;
import hudson.slaves.Cloud;
import hudson.util.Secret;
import hudson.util.VersionNumber;
import hudson.util.XStream2;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javaposse.jobdsl.dsl.AbstractJobManagement;
import javaposse.jobdsl.dsl.DslException;
import javaposse.jobdsl.dsl.DslScriptException;
import javaposse.jobdsl.dsl.ExtensibleContext;
import javaposse.jobdsl.dsl.JobConfigurationNotFoundException;
import javaposse.jobdsl.dsl.NameNotProvidedException;
import javaposse.jobdsl.dsl.UserContent;
import javaposse.jobdsl.plugin.ExtensionPointHelper.DslExtension;
import javax.xml.transform.Source;
import javax.xml.transform.stream.StreamSource;
import jenkins.branch.OrganizationFolder;
import jenkins.model.DirectlyModifiableTopLevelItemGroup;
import jenkins.model.Jenkins;
import jenkins.model.ModifiableTopLevelItemGroup;
import jenkins.util.xml.XMLUtils;
import org.apache.commons.io.FilenameUtils;
import org.custommonkey.xmlunit.Diff;
import org.custommonkey.xmlunit.XMLUnit;
import org.jenkinsci.plugins.vSphereCloud;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

/**
 * Manages Jenkins jobs, providing facilities to retrieve and create / update.
 */
public class JenkinsJobManagement extends AbstractJobManagement {
    private static final Logger LOGGER = Logger.getLogger(JenkinsJobManagement.class.getName());
    private static final String FOLDER_CONFIG_FILE_PROPERTY =
            "org.jenkinsci.plugins.configfiles.folder.FolderConfigFileProperty";

    private final Map<String, ?> envVars;
    private final Run<?, ?> run;
    private final FilePath workspace;
    private final Item project;
    private final LookupStrategy lookupStrategy;
    private final Map<javaposse.jobdsl.dsl.Item, DslEnvironment> environments = new HashMap<>();
    private boolean failOnMissingPlugin;
    private boolean failOnSeedCollision;
    private boolean unstableOnDeprecation;
    private DryRun dryRun;

    public JenkinsJobManagement(
            PrintStream outputLogger,
            Map<String, ?> envVars,
            Run<?, ?> run,
            FilePath workspace,
            LookupStrategy lookupStrategy) {
        super(outputLogger);
        this.envVars = envVars;
        this.run = run;
        this.workspace = workspace;
        this.project = run == null ? null : run.getParent();
        this.lookupStrategy = lookupStrategy;
    }

    public JenkinsJobManagement(PrintStream outputLogger, Map<String, ?> envVars, File workspace) {
        this(outputLogger, envVars, null, new FilePath(workspace.getAbsoluteFile()), LookupStrategy.JENKINS_ROOT);
    }

    void setDryRun(DryRun dryRun) {
        this.dryRun = dryRun;
    }

    @SuppressWarnings("WeakerAccess") // JENKINS-45921
    public void setFailOnMissingPlugin(boolean failOnMissingPlugin) {
        this.failOnMissingPlugin = failOnMissingPlugin;
    }

    void setFailOnSeedCollision(boolean failOnSeedCollision) {
        this.failOnSeedCollision = failOnSeedCollision;
    }

    void setUnstableOnDeprecation(boolean unstableOnDeprecation) {
        this.unstableOnDeprecation = unstableOnDeprecation;
    }

    @Override
    public String getConfig(String path) throws JobConfigurationNotFoundException {
        LOGGER.log(Level.INFO, format("Getting config for Job %s", path));
        String xml;

        if (path.isEmpty()) {
            throw new JobConfigurationNotFoundException(path);
        }

        if (dryRun != null) {
            String proposed = dryRun.getConfig(path);
            if (proposed != null) {
                return proposed;
            }
        }

        try {
            xml = lookupJob(path);
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, format("Named Job Config not found: %s", path));
            throw new JobConfigurationNotFoundException(path);
        }

        LOGGER.log(Level.FINE, format("Job config %s", xml));
        return xml;
    }

    @Override
    public boolean createOrUpdateConfig(javaposse.jobdsl.dsl.Item dslItem, boolean ignoreExisting)
            throws NameNotProvidedException {
        String path = dslItem.getName();

        LOGGER.log(Level.INFO, format("createOrUpdateConfig for %s", path));

        validateNameArg(path);

        AbstractItem item = lookupStrategy.getItem(project, path, AbstractItem.class);
        String jobName = FilenameUtils.getName(path);
        Jenkins.checkGoodName(jobName);

        if (dryRun != null && item == null) {
            item = dryRun.renamedItem(path);
            if (item == null && ignoreExisting && dryRun.getConfig(path) != null) {
                return false;
            }
        }

        if (item == null) {
            createNewItem(path, dslItem);
            return true;
        } else if (!ignoreExisting) {
            if (failOnSeedCollision) {
                // fail if the item being created is already managed by another seed job
                String seedJobName = project.getFullName();
                if (seedJobName != null) {
                    DescriptorImpl descriptor = Jenkins.get().getDescriptorByType(DescriptorImpl.class);
                    SeedReference seedReference =
                            descriptor.getGeneratedJobMap().get(item.getFullName());
                    if (seedReference != null) {
                        String existingSeedJobName = seedReference.getSeedJobName();
                        if (!seedJobName.equals(existingSeedJobName)
                                && Jenkins.get().getItemByFullName(existingSeedJobName) != null) {
                            throw new DslException(format(
                                    Messages.CreateOrUpdateConfigFile_SeedCollision(), path, existingSeedJobName));
                        }
                    }
                }
            }
            return updateExistingItem(item, dslItem);
        }
        return false;
    }

    @Override
    public void createOrUpdateView(String path, String config, boolean ignoreExisting) {
        validateUpdateArgs(path, config);
        String viewBaseName = FilenameUtils.getName(path);
        Jenkins.checkGoodName(viewBaseName);
        try {
            ItemGroup parent = lookupStrategy.getParent(project, path);
            if (dryRun != null && parent == null && dryRun.hasParent(path)) {
                dryRun.report("create view", path);
                return;
            }
            if (parent instanceof ViewGroup) {
                ViewGroup parentGroup = (ViewGroup) parent;
                View view = parentGroup.getView(viewBaseName);
                if (view != null && ignoreExisting) {
                    return;
                }

                InputStream inputStream = new ByteArrayInputStream(config.getBytes(UTF_8));
                boolean replace = view != null && viewTypeChanged(view, inputStream);
                if (view == null || replace) {
                    if (parent instanceof ModifiableViewGroup group) {
                        group.checkPermission(View.CREATE);
                        if (dryRun != null) {
                            dryRun.report(replace ? "replace view" : "create view", path);
                        } else {
                            group.addView(createViewFromXML(viewBaseName, inputStream));
                            if (replace) {
                                // add the new view first, Jenkins does not allow to delete the last view
                                group.deleteView(view);
                            }
                        }
                    } else {
                        throw new DslException(format(
                                Messages.CreateView_UnsupportedParent(), parent.getFullName(), parent.getClass()));
                    }
                } else if (dryRun != null) {
                    view.checkPermission(View.CONFIGURE);
                    dryRun.report("update view", path);
                } else {
                    inputStream.reset();
                    view.updateByXml(new StreamSource(inputStream));
                }
            } else if (parent == null) {
                throw new DslException(format(Messages.CreateView_UnknownParent(), path));
            } else {
                throw new DslException(
                        format(Messages.CreateView_UnsupportedParent(), parent.getFullName(), parent.getClass()));
            }
        } catch (IOException e) {
            throw new DslException(e);
        }
    }

    @Override
    public void createOrUpdateUserContent(UserContent userContent, boolean ignoreExisting) {
        // As in git-userContent-plugin:
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);
        try {
            FilePath file = Jenkins.get().getRootPath().child("userContent").child(userContent.getPath());
            if (!(file.exists() && ignoreExisting)) {
                if (dryRun != null) {
                    dryRun.report("write user content", userContent.getPath());
                    return;
                }
                file.getParent().mkdirs();
                file.copyFrom(userContent.getContent());
            }
        } catch (Exception e) {
            throw new DslException(
                    format(Messages.CreateOrUpdateUserContent_Exception(), userContent.getPath(), e.getMessage()));
        }
    }

    @Override
    public Map<String, Object> getParameters() {
        Map<String, Object> result = new HashMap<>(envVars);
        if (project != null && !result.containsKey("SEED_JOB")) {
            result.put("SEED_JOB", project);
        }
        return result;
    }

    @Override
    public void queueJob(String path) throws NameNotProvidedException {
        validateNameArg(path);

        BuildableItem project = lookupStrategy.getItem(this.project, path, BuildableItem.class);
        if (dryRun != null) {
            if (project != null) {
                project.checkPermission(Item.BUILD);
            }
            if (project != null || dryRun.getConfig(path) != null) {
                dryRun.report("queue", path);
            } else {
                logWarning("No job to queue named " + path);
            }
            return;
        }
        project.checkPermission(Item.BUILD);

        LOGGER.log(Level.INFO, format("Scheduling build of %s from %s", path, project.getName()));
        project.scheduleBuild(run == null ? new JobDslCause() : new Cause.UpstreamCause(run));
    }

    @Override
    public InputStream streamFileInWorkspace(String relLocation) throws IOException, InterruptedException {
        if (project != null) {
            project.checkPermission(Item.WORKSPACE);
        }
        FilePath filePath = locateValidFileInWorkspace(workspace, relLocation);
        return filePath.read();
    }

    @Override
    public String readFileInWorkspace(String relLocation) throws IOException, InterruptedException {
        if (project != null) {
            project.checkPermission(Item.WORKSPACE);
        }
        FilePath filePath = locateValidFileInWorkspace(workspace, relLocation);
        return filePath.readToString();
    }

    @Override
    public String readFileInWorkspace(String jobName, String relLocation) throws IOException, InterruptedException {
        Item item = Jenkins.get().getItemByFullName(jobName);
        if (item instanceof AbstractProject) {
            item.checkPermission(Item.WORKSPACE);
            FilePath workspace = ((AbstractProject) item).getSomeWorkspace();
            if (workspace != null) {
                try {
                    return locateValidFileInWorkspace(workspace, relLocation).readToString();
                } catch (DslScriptException e) {
                    logWarning(format(Messages.ReadFileFromWorkspace_JobFileNotFound(), relLocation, jobName));
                }
            } else {
                logWarning(format(Messages.ReadFileFromWorkspace_WorkspaceNotFound(), relLocation, jobName));
            }
        } else {
            logWarning(format(Messages.ReadFileFromWorkspace_JobNotFound(), relLocation, jobName));
        }
        return null;
    }

    @Override
    public void logPluginDeprecationWarning(String pluginShortName, String minimumVersion) {
        Plugin plugin = Jenkins.get().getPlugin(pluginShortName);
        if (plugin != null && plugin.getWrapper().getVersionNumber().isOlderThan(new VersionNumber(minimumVersion))) {
            logDeprecationWarning(
                    "support for " + plugin.getWrapper().getDisplayName() + " versions older than " + minimumVersion);
        }
    }

    @Override
    protected void logDeprecationWarning(String subject, String details) {
        super.logDeprecationWarning(subject, details);
        if (unstableOnDeprecation && run != null) {
            run.setResult(UNSTABLE);
        }
    }

    @Override
    public void requirePlugin(String pluginShortName) {
        requirePlugin(pluginShortName, false);
    }

    @Override
    public void requirePlugin(String pluginShortName, boolean failIfMissing) {
        Plugin plugin = Jenkins.get().getPlugin(pluginShortName);
        if (plugin == null) {
            failOrMarkBuildAsUnstable(
                    "plugin '" + pluginShortName + "' needs to be installed", failIfMissing || failOnMissingPlugin);
        }
    }

    @Override
    public void requireMinimumPluginVersion(String pluginShortName, String version) {
        requireMinimumPluginVersion(pluginShortName, version, false);
    }

    @Override
    public void requireMinimumPluginVersion(String pluginShortName, String version, boolean failIfMissing) {
        Plugin plugin = Jenkins.get().getPlugin(pluginShortName);
        if (plugin == null) {
            failOrMarkBuildAsUnstable(
                    "version " + version + " or later of plugin '" + pluginShortName + "' needs to be installed",
                    failIfMissing || failOnMissingPlugin);
        } else if (plugin.getWrapper().getVersionNumber().isOlderThan(new VersionNumber(version))) {
            failOrMarkBuildAsUnstable(
                    "plugin '" + pluginShortName + "' needs to be updated to version " + version + " or later",
                    failIfMissing || failOnMissingPlugin);
        }
    }

    @Override
    public void requireMinimumCoreVersion(String version) {
        if (!isMinimumCoreVersion(version)) {
            failOrMarkBuildAsUnstable("Jenkins needs to be updated to version " + version + " or later", false);
        }
    }

    @Override
    public boolean isMinimumPluginVersionInstalled(String pluginShortName, String version) {
        Plugin plugin = Jenkins.get().getPlugin(pluginShortName);
        return plugin != null && !plugin.getWrapper().getVersionNumber().isOlderThan(new VersionNumber(version));
    }

    @Override
    public boolean isMinimumCoreVersion(String version) {
        return !Jenkins.getVersion().isOlderThan(new VersionNumber(version));
    }

    @Override
    public Integer getVSphereCloudHash(String name) {
        Jenkins jenkins = Jenkins.get();
        if (jenkins.getPlugin("vsphere-cloud") != null) {
            for (Cloud cloud : jenkins.clouds) {
                if (cloud instanceof vSphereCloud
                        && ((vSphereCloud) cloud).getVsDescription().equals(name)) {
                    return ((vSphereCloud) cloud).getHash();
                }
            }
        }
        return null;
    }

    @Override
    public void renameJobMatching(final String previousNames, String destination) throws IOException {
        final ItemGroup context = lookupStrategy.getContext(project);
        Collection<Job> items = Jenkins.get().getAllItems(Job.class);
        Collection<Job> matchingJobs = Collections2.filter(
                items, topLevelItem -> topLevelItem.getRelativeNameFrom(context).matches(previousNames));
        if (matchingJobs.size() == 1) {
            Job from = matchingJobs.iterator().next();
            if (dryRun != null) {
                dryRun.rename(from, destination);
            } else {
                renameJob(from, destination);
            }
        } else if (matchingJobs.size() > 1) {
            throw new DslException(format(Messages.RenameJobMatching_MultipleJobsFound(), matchingJobs));
        }
    }

    @Override
    public Set<String> getPermissions(String descriptorId) {
        return PermissionsHelper.getPermissions(descriptorId);
    }

    @Override
    public Node callExtension(
            String name, javaposse.jobdsl.dsl.Item item, Class<? extends ExtensibleContext> contextType, Object... args)
            throws Throwable {
        Set<DslExtension> candidates = ExtensionPointHelper.findExtensionPoints(name, contextType, args);
        if (candidates.isEmpty()) {
            LOGGER.fine(
                    "Found no extension which provides method " + name + " with arguments " + Arrays.toString(args));
            return null;
        } else if (candidates.size() > 1) {
            throw new DslException(format(
                    Messages.CallExtension_MultipleCandidates(),
                    name,
                    Arrays.toString(args),
                    Arrays.toString(candidates.toArray())));
        }

        try {
            DslExtension extension = Iterables.getOnlyElement(candidates);
            if (extension.isDeprecated()) {
                logDeprecationWarning(name);
            }
            Object result = extension.call(getSession(item), this, args);
            return result == null ? NO_VALUE : new XmlParser().parseText(Items.XSTREAM2.toXML(result));
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private void failOrMarkBuildAsUnstable(String message, boolean fail) {
        if (fail) {
            throw new DslScriptException(message);
        } else {
            logWarning(message);
            if (run != null) {
                run.setResult(UNSTABLE);
            }
        }
    }

    private FilePath locateValidFileInWorkspace(FilePath workspace, String relLocation)
            throws IOException, InterruptedException {
        FilePath filePath = workspace.child(relLocation);
        if (!filePath.exists()) {
            throw new DslScriptException(format("File %s does not exist in workspace", relLocation));
        }
        return filePath;
    }

    private String lookupJob(String path) throws IOException {
        LOGGER.log(Level.FINE, format("Looking up item %s", path));

        AbstractItem item = lookupStrategy.getItem(project, path, AbstractItem.class);
        if (item != null) {
            item.checkPermission(Item.EXTENDED_READ);
            XmlFile xmlFile = item.getConfigFile();
            String jobXml = xmlFile.asString();
            LOGGER.log(Level.FINE, format("Looked up item with config %s", jobXml));
            return jobXml;
        } else {
            LOGGER.log(Level.WARNING, format("No item called %s could be found.", path));
            throw new IOException(format("No item called %s could be found.", path));
        }
    }

    // Matches the Jenkins encrypted-Secret wire format: a base64 payload in braces.
    private static final Pattern ENCRYPTED_SECRET = Pattern.compile("\\{[A-Za-z0-9+/]+={0,2}\\}");

    /**
     * Replaces every encrypted {@link Secret} payload in the given XML with a stable digest of
     * its decrypted plaintext, so that two serializations of the same secret (which use a random
     * IV and therefore differ byte-for-byte) compare as equal. Non-secret matches are left
     * untouched. The digest is hex-encoded so the substituted value is always XML-safe even when
     * the plaintext contains metacharacters such as {@code &} or {@code <}; a raw plaintext would
     * otherwise produce malformed XML and make the comparison fail, causing spurious updates.
     */
    private static String normalizeSecrets(String xml) {
        Matcher m = ENCRYPTED_SECRET.matcher(xml);
        StringBuilder sb = new StringBuilder(xml.length());
        while (m.find()) {
            String replacement = m.group();
            try {
                Secret secret = Secret.decrypt(m.group());
                if (secret != null) {
                    replacement = "SECRET:" + sha256Hex(secret.getPlainText());
                }
            } catch (RuntimeException ignored) {
                // Not a decryptable secret - keep the original text.
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Removes state that Jenkins rebuilds when it loads an item and that therefore cannot carry a
     * configuration change: {@code owner} back-references to the item itself (e.g. the owner of a
     * branch project factory), which are set again on load, and an empty actions list on the item,
     * which loads the same way as a missing one. Generated configs often lack both, e.g. for
     * multibranch jobs or for nodes replaced through the dynamic DSL or a configure block, so
     * without this such items compare as changed on every seed run. Package-private for testing.
     */
    static Document normalizeLoadTimeState(String xml) throws IOException, SAXException {
        Document document = XMLUtils.parse(new StringReader(xml));
        Element root = document.getDocumentElement();
        removeOwnerReferences(root, 1);
        for (org.w3c.dom.Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element && "actions".equals(child.getNodeName()) && !hasChildElements(child)) {
                root.removeChild(child);
                break;
            }
        }
        return document;
    }

    /**
     * Removes {@code owner} elements whose only content is an XStream reference to the item itself,
     * i.e. a reference made only of {@code ..} steps that leads back to the document root element.
     *
     * @param depth the depth of the children of {@code element}, the root's children having depth 1
     */
    private static void removeOwnerReferences(Element element, int depth) {
        String referenceToRoot = String.join("/", Collections.nCopies(depth, ".."));
        org.w3c.dom.Node child = element.getFirstChild();
        while (child != null) {
            org.w3c.dom.Node next = child.getNextSibling();
            if (child instanceof Element) {
                Element childElement = (Element) child;
                if ("owner".equals(childElement.getNodeName())
                        && !hasChildElements(childElement)
                        && referenceToRoot.equals(childElement.getAttribute("reference"))) {
                    element.removeChild(childElement);
                } else {
                    removeOwnerReferences(childElement, depth + 1);
                }
            }
            child = next;
        }
    }

    private static boolean hasChildElements(org.w3c.dom.Node node) {
        for (org.w3c.dom.Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element) {
                return true;
            }
        }
        return false;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is a required algorithm on every JRE, so this should never happen.
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private boolean updateExistingItem(AbstractItem item, javaposse.jobdsl.dsl.Item dslItem) {
        mergeCredentials(item, dslItem);
        String config = mergeConfigFiles(item, dslItem);

        item.checkPermission(Item.EXTENDED_READ);

        // Leverage XMLUnit to perform diffs
        Diff diff;
        try {
            String oldJob = item.getConfigFile().asString();
            // Jenkins persists job configs through XStream, which adds plugin version
            // attributes (plugin="name@version") and plugin-default sub-elements that
            // the Job DSL generated XML omits, and also differs in indentation,
            // sibling element order and XML version/quote escaping. On top of that the
            // stored configs are themselves a mix of raw Job DSL form (version="1.0")
            // and XStream form (version='1.1'), depending on whether Jenkins ever
            // re-saved the job. Left uncorrected this makes almost every persisted job
            // compare as "changed" on every seed run, causing a mass re-serialization
            // storm (JENKINS-38741). Canonicalize BOTH the stored and the generated
            // XML through the very same serializer so the on-disk format is irrelevant
            // on both sides, then compare strictly. Because both sides go through the
            // same serializer, cosmetic drift (attributes, defaults, indentation, the
            // element order that XStream itself normalizes) is already resolved, while
            // meaningful ordering that XStream preserves - e.g. the order of build
            // steps or publishers - is still compared, so a genuine reordering is
            // correctly detected as a change.
            XMLUnit.setIgnoreWhitespace(true);
            XMLUnit.setIgnoreComments(true);
            try {
                // Secret-typed fields (e.g. remote-trigger authToken, passwords) are
                // re-encrypted with a fresh random IV on every serialization, so their
                // ciphertext differs on each write even when the underlying value is
                // unchanged. Replace them with a stable digest of their plaintext on both
                // sides so only a real secret change is treated as a difference.
                Document canonicalOld =
                        normalizeLoadTimeState(normalizeSecrets(Items.XSTREAM2.toXML(Items.XSTREAM2.fromXML(oldJob))));
                Document canonicalNew =
                        normalizeLoadTimeState(normalizeSecrets(Items.XSTREAM2.toXML(Items.XSTREAM2.fromXML(config))));
                diff = new Diff(canonicalOld, canonicalNew);
            } catch (Exception canonEx) {
                // Canonicalization failed for one side; compare the raw strings on both
                // so we never compare a canonical form against a raw one. At worst we
                // update as the unpatched plugin would have.
                LOGGER.log(
                        Level.FINE,
                        format("Could not canonicalize config for %s: %s", item.getName(), canonEx.getMessage()));
                diff = new Diff(oldJob, config);
            }
            if (diff.identical()) {
                LOGGER.log(Level.FINE, format("Item %s is identical", item.getName()));
                if (dryRun == null) {
                    notifyItemUpdated(item, dslItem);
                }
                return false;
            }
        } catch (Exception e) {
            // It's not a big deal if we can't diff, we'll just move on
            LOGGER.warning(e.getMessage());
        }

        checkItemType(item, dslItem);

        if (dryRun != null) {
            item.checkPermission(Item.CONFIGURE);
            dryRun.record(dslItem, config, false);
            return true;
        }

        LOGGER.log(Level.FINE, format("Updating item %s as %s", item.getName(), config));
        Source streamSource = new StreamSource(new StringReader(config));
        try {
            item.updateByXml(streamSource);
            notifyItemUpdated(item, dslItem);
        } catch (IOException e) {
            throw new DslException(e);
        }
        return true;
    }

    private void checkItemType(AbstractItem item, javaposse.jobdsl.dsl.Item dslItem) {
        Node oldConfig;

        item.checkPermission(Item.EXTENDED_READ);
        try {
            oldConfig = new XmlParser().parse(item.getConfigFile().getFile());
        } catch (Exception e) {
            throw new DslException(
                    format(
                            Messages.UpdateExistingItem_CouldNotReadConfig(),
                            item.getConfigFile().getFile().getAbsolutePath(),
                            item.getFullName()),
                    e);
        }

        if (!oldConfig.name().equals(dslItem.getNode().name())) {
            throw new DslException(format(Messages.UpdateExistingItem_ItemTypeDoesNotMatch(), item.getFullName()));
        }
    }

    private boolean viewTypeChanged(View view, InputStream config) throws IOException {
        Class viewType = Jenkins.XSTREAM2
                .getMapper()
                .realClass(XStream2.getDefaultDriver().createReader(config).getNodeName());
        config.reset();
        return !viewType.equals(view.getClass());
    }

    private void createNewItem(String path, javaposse.jobdsl.dsl.Item dslItem) {
        String config = dslItem.getXml();
        try {
            ItemGroup parent = lookupStrategy.getParent(project, path);
            String itemName = FilenameUtils.getName(path);
            if (dryRun != null && parent == null && dryRun.hasParent(path)) {
                dryRun.record(dslItem, config, true);
            } else if (parent instanceof ModifiableTopLevelItemGroup group) {
                if (dryRun != null) {
                    if (group instanceof AccessControlled controlled) {
                        controlled.checkPermission(Item.CREATE);
                    }
                    dryRun.record(dslItem, config, true);
                    return;
                }
                LOGGER.log(Level.FINE, format("Creating item as %s", config));
                InputStream is = new ByteArrayInputStream(config.getBytes(UTF_8));
                Item project = JobConfigHistoryListener.createProjectFromXML(group, itemName, is);
                notifyItemCreated(project, dslItem);
            } else if (parent == null) {
                throw new DslException(format(Messages.CreateItem_UnknownParent(), path));
            } else {
                throw new DslException(
                        format(Messages.CreateItem_UnsupportedParent(), parent.getFullName(), parent.getClass()));
            }
        } catch (IOException e) {
            throw new DslException(e);
        }
    }

    private void notifyItemCreated(Item item, javaposse.jobdsl.dsl.Item dslItem) {
        DslEnvironment session = getSession(dslItem);
        for (ContextExtensionPoint extensionPoint : ContextExtensionPoint.all()) {
            extensionPoint.notifyItemCreated(item, session);
        }
    }

    private void notifyItemUpdated(Item item, javaposse.jobdsl.dsl.Item dslItem) {
        DslEnvironment session = getSession(dslItem);
        for (ContextExtensionPoint extensionPoint : ContextExtensionPoint.all()) {
            extensionPoint.notifyItemUpdated(item, session);
        }
    }

    private DslEnvironment getSession(javaposse.jobdsl.dsl.Item item) {
        if (item == null) {
            return null;
        }
        DslEnvironment session = environments.get(item);
        if (session == null) {
            session = new DslEnvironmentImpl(this, item);
            environments.put(item, session);
        }
        return session;
    }

    private void renameJob(Job from, String to) throws IOException {
        LOGGER.info(format("Renaming job %s to %s", from.getFullName(), to));

        ItemGroup fromParent = from.getParent();
        ItemGroup toParent = lookupStrategy.getParent(project, to);
        if (toParent == null) {
            throw new DslException(format(Messages.RenameJobMatching_UnknownParent(), from.getFullName(), to));
        }
        if (fromParent != toParent) {
            LOGGER.info(format("Moving Job %s to folder %s", fromParent.getFullName(), toParent.getFullName()));
            if (toParent instanceof DirectlyModifiableTopLevelItemGroup) {
                DirectlyModifiableTopLevelItemGroup itemGroup = (DirectlyModifiableTopLevelItemGroup) toParent;
                move(from, itemGroup);
            } else {
                throw new DslException(format(
                        Messages.RenameJobMatching_DestinationNotFolder(), from.getFullName(), toParent.getFullName()));
            }
        }
        from.renameTo(FilenameUtils.getName(to));
    }

    private void mergeCredentials(AbstractItem item, javaposse.jobdsl.dsl.Item dslItem) {
        Optional<AbstractFolderProperty<?>> maybeProperty = Optional.empty();
        if (item instanceof Folder) {
            Folder folder = (Folder) item;
            maybeProperty = folder.getProperties().stream()
                    .filter(p -> p instanceof FolderCredentialsProperty)
                    .findFirst();
        }
        if (item instanceof OrganizationFolder) {
            OrganizationFolder folder = (OrganizationFolder) item;
            maybeProperty = folder.getProperties().stream()
                    .filter(p -> p instanceof FolderCredentialsProperty)
                    .findFirst();
        }
        if (maybeProperty.isPresent()) {
            LOGGER.log(Level.FINE, format("Merging credentials for %s", item.getName()));
            DslItemConfigurer.mergeCredentials(maybeProperty.get(), dslItem);
        }
    }

    /**
     * Returns the XML of the DSL item. It keeps the files that users have added on the "Config Files" page of a folder,
     * unless the script defines the files itself. Like credentials, they are not part of the folder's own configuration
     * page.
     */
    private String mergeConfigFiles(AbstractItem item, javaposse.jobdsl.dsl.Item dslItem) {
        if (item instanceof AbstractFolder) {
            for (AbstractFolderProperty<?> property : ((AbstractFolder<?>) item).getProperties()) {
                // The Config File Provider Plugin is optional, so its class must not be referenced here.
                if (property.getClass().getName().equals(FOLDER_CONFIG_FILE_PROPERTY)) {
                    LOGGER.log(Level.FINE, format("Merging config files for %s", item.getName()));
                    return DslItemConfigurer.mergeConfigFiles(property, dslItem);
                }
            }
        }
        return dslItem.getXml();
    }

    @SuppressWarnings("unchecked")
    private static <I extends AbstractItem & TopLevelItem> void move(
            Item item, DirectlyModifiableTopLevelItemGroup destination) throws IOException {
        Items.move((I) item, destination);
    }

    private static class JobDslCause extends Cause {
        @Override
        public String getShortDescription() {
            return "Started by a Job DSL script";
        }
    }
}
