package javaposse.jobdsl.plugin;

import static hudson.Util.fixEmptyAndTrim;
import static java.lang.String.format;
import static javaposse.jobdsl.plugin.actions.GeneratedObjectsAction.extractGeneratedObjects;
import static javaposse.jobdsl.plugin.actions.GeneratedObjectsAction.findLastBuildAction;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import com.google.common.base.Predicate;
import com.google.common.base.Predicates;
import com.google.common.collect.Collections2;
import com.google.common.collect.Iterables;
import com.google.common.collect.Sets;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.AbortException;
import hudson.EnvVars;
import hudson.ExtensionList;
import hudson.ExtensionListListener;
import hudson.FilePath;
import hudson.Launcher;
import hudson.PluginWrapper;
import hudson.Util;
import hudson.model.AbstractBuild;
import hudson.model.AbstractItem;
import hudson.model.Descriptor;
import hudson.model.Item;
import hudson.model.ItemGroup;
import hudson.model.Items;
import hudson.model.Job;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.model.View;
import hudson.model.ViewGroup;
import hudson.tasks.Builder;
import hudson.util.VersionNumber;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import javaposse.jobdsl.dsl.DslException;
import javaposse.jobdsl.dsl.GeneratedConfigFile;
import javaposse.jobdsl.dsl.GeneratedItems;
import javaposse.jobdsl.dsl.GeneratedJob;
import javaposse.jobdsl.dsl.GeneratedUserContent;
import javaposse.jobdsl.dsl.GeneratedView;
import javaposse.jobdsl.dsl.JobManagement;
import javaposse.jobdsl.dsl.ScriptRequest;
import javaposse.jobdsl.plugin.actions.GeneratedConfigFilesAction;
import javaposse.jobdsl.plugin.actions.GeneratedConfigFilesBuildAction;
import javaposse.jobdsl.plugin.actions.GeneratedJobsAction;
import javaposse.jobdsl.plugin.actions.GeneratedJobsBuildAction;
import javaposse.jobdsl.plugin.actions.GeneratedObjectsRunAction;
import javaposse.jobdsl.plugin.actions.GeneratedPathsRunAction;
import javaposse.jobdsl.plugin.actions.GeneratedUserContentsAction;
import javaposse.jobdsl.plugin.actions.GeneratedUserContentsBuildAction;
import javaposse.jobdsl.plugin.actions.GeneratedViewsAction;
import javaposse.jobdsl.plugin.actions.GeneratedViewsBuildAction;
import jenkins.model.Jenkins;
import jenkins.model.ParameterizedJobMixIn.ParameterizedJob;
import jenkins.tasks.SimpleBuildStep;
import org.acegisecurity.AccessDeniedException;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.jenkinsci.plugins.configfiles.GlobalConfigFiles;
import org.jenkinsci.plugins.scriptsecurity.scripts.ApprovalContext;
import org.jenkinsci.plugins.scriptsecurity.scripts.ScriptApproval;
import org.jenkinsci.plugins.scriptsecurity.scripts.languages.GroovyLanguage;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

/**
 * This Builder keeps a list of job DSL scripts, and when prompted, executes these to create /
 * update Jenkins jobs.
 */
public class ExecuteDslScripts extends Builder implements SimpleBuildStep {
    private static final Logger LOGGER = Logger.getLogger(ExecuteDslScripts.class.getName());
    private static final String SHELVE_VERSION = "3.3196.v0052de37a_8d3";

    private static volatile boolean rebootRequired;

    /**
     * Newline-separated list of locations to load as dsl scripts.
     */
    private String targets;

    /**
     * Text of a dsl script.
     */
    private String scriptText;

    /**
     * Whether we're using some text for the script directly
     */
    private Boolean usingScriptText;

    private boolean sandbox;

    private boolean ignoreExisting;

    private boolean dryRun;

    private boolean ignoreMissingFiles;

    private boolean failOnMissingPlugin;

    private boolean failOnSeedCollision;

    private boolean unstableOnDeprecation;

    private RemovedJobAction removedJobAction = RemovedJobAction.IGNORE;

    private RemovedViewAction removedViewAction = RemovedViewAction.IGNORE;

    private RemovedConfigFilesAction removedConfigFilesAction = RemovedConfigFilesAction.IGNORE;

    private LookupStrategy lookupStrategy = LookupStrategy.JENKINS_ROOT;

    private String additionalClasspath;

    private Map<String, Object> additionalParameters;

    static {
        ExtensionList.lookup(Descriptor.class).addListener(new ExtensionListListener() {
            @Override
            public void onChange() {
                rebootRequired = true;
            }
        });
    }

    @DataBoundConstructor
    public ExecuteDslScripts() {}

    ExecuteDslScripts(String scriptText) {
        this.usingScriptText = true;
        this.scriptText = scriptText;
        this.targets = null;
        this.ignoreExisting = false;
        this.failOnSeedCollision = false;
        this.removedJobAction = RemovedJobAction.DISABLE;
        this.additionalClasspath = null;
    }

    public String getTargets() {
        return !this.isUsingScriptText() ? this.targets : null;
    }

    @DataBoundSetter
    public void setTargets(String targets) {
        this.targets = fixEmptyAndTrim(targets);
    }

    public String getScriptText() {
        return this.isUsingScriptText() ? this.scriptText : null;
    }

    @DataBoundSetter
    public void setScriptText(String scriptText) {
        this.scriptText = fixEmptyAndTrim(scriptText);
    }

    public boolean isUsingScriptText() {
        return usingScriptText == null ? (targets == null) : usingScriptText;
    }

    // We want to be able to set this, but we never want it to return a value.
    // This will prevent the snippet generator generating output for this field,
    // while also not throwing an exception due to missing getter.
    public Boolean getUseScriptText() {
        return null;
    }

    // This property is optional and one-directional (set only).
    // It is set only from the UI and will force usingScriptText to true or
    // false, based on the UI databound value.
    @DataBoundSetter
    public void setUseScriptText(Boolean value) {
        this.usingScriptText = value;
    }

    public boolean isSandbox() {
        return sandbox;
    }

    @DataBoundSetter
    public void setSandbox(boolean sandbox) {
        this.sandbox = sandbox;
    }

    public boolean isIgnoreMissingFiles() {
        return !this.isUsingScriptText() && this.ignoreMissingFiles;
    }

    @DataBoundSetter
    public void setIgnoreMissingFiles(boolean ignoreMissingFiles) {
        this.ignoreMissingFiles = ignoreMissingFiles;
    }

    public boolean isIgnoreExisting() {
        return ignoreExisting;
    }

    @DataBoundSetter
    public void setIgnoreExisting(boolean ignoreExisting) {
        this.ignoreExisting = ignoreExisting;
    }

    public boolean isDryRun() {
        return dryRun;
    }

    @DataBoundSetter
    public void setDryRun(boolean dryRun) {
        this.dryRun = dryRun;
    }

    public boolean isFailOnMissingPlugin() {
        return failOnMissingPlugin;
    }

    @DataBoundSetter
    public void setFailOnMissingPlugin(boolean failOnMissingPlugin) {
        this.failOnMissingPlugin = failOnMissingPlugin;
    }

    public boolean isFailOnSeedCollision() {
        return failOnSeedCollision;
    }

    @DataBoundSetter
    public void setFailOnSeedCollision(boolean failOnSeedCollision) {
        this.failOnSeedCollision = failOnSeedCollision;
    }

    public boolean isUnstableOnDeprecation() {
        return unstableOnDeprecation;
    }

    @DataBoundSetter
    public void setUnstableOnDeprecation(boolean unstableOnDeprecation) {
        this.unstableOnDeprecation = unstableOnDeprecation;
    }

    static boolean isShelvingAvailable() {
        PluginWrapper plugin = Jenkins.get().getPluginManager().getPlugin("shelve-project-plugin");
        return plugin != null
                && plugin.isActive()
                && !plugin.getVersionNumber().isOlderThan(new VersionNumber(SHELVE_VERSION));
    }

    public RemovedJobAction getRemovedJobAction() {
        return removedJobAction;
    }

    @DataBoundSetter
    public void setRemovedJobAction(RemovedJobAction removedJobAction) {
        this.removedJobAction = removedJobAction;
    }

    public RemovedViewAction getRemovedViewAction() {
        return removedViewAction;
    }

    @DataBoundSetter
    public void setRemovedViewAction(RemovedViewAction removedViewAction) {
        this.removedViewAction = removedViewAction;
    }

    /**
     * @since 1.62
     */
    public RemovedConfigFilesAction getRemovedConfigFilesAction() {
        return removedConfigFilesAction;
    }

    /**
     * @since 1.62
     */
    @DataBoundSetter
    public void setRemovedConfigFilesAction(RemovedConfigFilesAction removedConfigFilesAction) {
        this.removedConfigFilesAction = removedConfigFilesAction;
    }

    public LookupStrategy getLookupStrategy() {
        return lookupStrategy == null ? LookupStrategy.JENKINS_ROOT : lookupStrategy;
    }

    @DataBoundSetter
    public void setLookupStrategy(LookupStrategy lookupStrategy) {
        this.lookupStrategy = lookupStrategy;
    }

    public String getAdditionalClasspath() {
        return additionalClasspath;
    }

    @DataBoundSetter
    public void setAdditionalClasspath(String additionalClasspath) {
        this.additionalClasspath = fixEmptyAndTrim(additionalClasspath);
    }

    public Map<String, Object> getAdditionalParameters() {
        return additionalParameters;
    }

    @DataBoundSetter
    public void setAdditionalParameters(Map<String, Object> additionalParameters) {
        this.additionalParameters = additionalParameters;
    }

    void configure(Item ancestor) {
        if (!sandbox
                && isUsingScriptText()
                && scriptText != null
                && ((DescriptorImpl) getDescriptor()).isSecurityEnabled()) {
            ScriptApproval.get()
                    .configuring(
                            scriptText,
                            GroovyLanguage.get(),
                            ApprovalContext.create().withCurrentUser().withItem(ancestor));
        }
    }

    private Object readResolve() {
        configure(null);
        return this;
    }

    /**
     * Runs every job DSL script provided in the plugin configuration, which results in new /
     * updated Jenkins jobs. The created / updated jobs are reported in the build result.
     */
    @Override
    public void perform(
            @NonNull Run<?, ?> run,
            @NonNull FilePath workspace,
            @NonNull Launcher launcher,
            @NonNull TaskListener listener)
            throws InterruptedException, IOException {
        if (removedJobAction == RemovedJobAction.SHELVE && !isShelvingAvailable()) {
            throw new AbortException("Shelving requires Shelve Project plugin " + SHELVE_VERSION + " or later.");
        }
        try {
            EnvVars env = run.getEnvironment(listener);
            if (run instanceof AbstractBuild) {
                env.putAll(((AbstractBuild<?, ?>) run).getBuildVariables());
            }

            Map<String, Object> binding = new HashMap<>(env);
            if (additionalParameters != null) {
                binding.putAll(additionalParameters);
            }
            DryRun preview = null;
            if (dryRun) {
                listener.getLogger().println("Job DSL dry run. Generated changes will not be applied.");
                binding.put("DRY_RUN", true);
                preview = new DryRun(listener.getLogger(), run.getParent(), getLookupStrategy());
            } else {
                binding.putIfAbsent("DRY_RUN", false);
            }

            JenkinsJobManagement jenkinsJobManagement =
                    new JenkinsJobManagement(listener.getLogger(), binding, run, workspace, getLookupStrategy());
            jenkinsJobManagement.setDryRun(preview);
            jenkinsJobManagement.setFailOnMissingPlugin(failOnMissingPlugin);
            jenkinsJobManagement.setFailOnSeedCollision(failOnSeedCollision);
            jenkinsJobManagement.setUnstableOnDeprecation(unstableOnDeprecation);
            JobManagement jobManagement = new InterruptibleJobManagement(jenkinsJobManagement);

            if (rebootRequired) {
                listener.getLogger().println(Messages.ExecuteDslScripts_RestartRequired());
            }

            try (ScriptRequestGenerator generator = new ScriptRequestGenerator(workspace, env)) {
                Set<ScriptRequest> scriptRequests = generator.getScriptRequests(
                        getTargets(),
                        isUsingScriptText(),
                        getScriptText(),
                        ignoreExisting,
                        isIgnoreMissingFiles(),
                        additionalClasspath);

                JenkinsDslScriptLoader dslScriptLoader;
                if (((DescriptorImpl) getDescriptor()).isSecurityEnabled()) {
                    if (sandbox) {
                        dslScriptLoader = new SandboxDslScriptLoader(jobManagement, run.getParent());
                    } else {
                        dslScriptLoader = new ScriptApprovalDslScriptLoader(jobManagement, run.getParent());
                    }
                } else {
                    dslScriptLoader = new JenkinsDslScriptLoader(jobManagement);
                }

                dslScriptLoader.setDryRun(preview);
                GeneratedItems generatedItems = dslScriptLoader.runScripts(scriptRequests);
                if (preview != null) {
                    previewRemovals(run, generatedItems, preview);
                    if (run.getAction(DryRun.History.class) == null
                            && run.getParent().getAction(GeneratedJobsAction.class) != null) {
                        run.addAction(new DryRun.History());
                    }
                    return;
                }
                Set<GeneratedJob> freshJobs = generatedItems.getJobs();
                Set<GeneratedView> freshViews = generatedItems.getViews();
                Set<GeneratedConfigFile> freshConfigFiles = generatedItems.getConfigFiles();
                Set<GeneratedUserContent> freshUserContents = generatedItems.getUserContents();

                // Save onto Builder, which belongs to a Project.
                addJobAction(run, new GeneratedJobsBuildAction(freshJobs, getLookupStrategy()));
                addJobAction(run, new GeneratedViewsBuildAction(freshViews, getLookupStrategy()));
                addJobAction(run, new GeneratedConfigFilesBuildAction(freshConfigFiles));
                addJobAction(run, new GeneratedUserContentsBuildAction(freshUserContents));

                updateTemplates(
                        run.getParent(),
                        listener,
                        new HashSet<>(
                                run.getAction(GeneratedJobsBuildAction.class).getModifiedObjects()),
                        freshJobs);
                updateGeneratedJobs(
                        run.getParent(), listener, freshJobs, run.getAction(GeneratedJobsBuildAction.class));
                updateGeneratedViews(run.getParent(), listener, run.getAction(GeneratedViewsBuildAction.class));
                updateGeneratedConfigFiles(
                        run.getParent(),
                        listener,
                        new HashSet<>(run.getAction(GeneratedConfigFilesBuildAction.class)
                                .getModifiedObjects()));
                updateGeneratedUserContents(
                        run.getParent(),
                        listener,
                        new HashSet<>(run.getAction(GeneratedUserContentsBuildAction.class)
                                .getModifiedObjects()));
            }
        } catch (RuntimeException e) {
            if (!(e instanceof DslException) && !(e instanceof AccessDeniedException)) {
                e.printStackTrace(listener.getLogger());
            }
            LOGGER.log(Level.FINE, String.format("Exception while processing DSL scripts: %s", e.getMessage()), e);
            throw new AbortException(e.getMessage());
        }
    }

    private static <T> Set<T> unreferenced(Set<T> previous, Set<T> proposed, GeneratedObjectsRunAction<T> applied) {
        // As for an applied step, include items from earlier Job DSL steps in this build.
        Set<T> removed = new LinkedHashSet<>(previous);
        removed.removeAll(proposed);
        if (applied != null) {
            removed.removeAll(applied.getModifiedObjects());
        }
        return removed;
    }

    /**
     * Scripts can refer to the same item by different paths, so compare the full names of the objects. The paths of
     * each build and each step have to be looked up with the strategy which has been used to generate the objects.
     */
    private static <T> Set<T> unreferenced(
            GeneratedPathsRunAction<T> previous, Set<String> referenced, BiFunction<T, LookupStrategy, String> name) {
        if (previous == null) {
            return new LinkedHashSet<>();
        }
        return previous.getModifiedObjects().stream()
                .filter(object -> previous.getPossibleLookupStrategies().stream()
                        .noneMatch(strategy -> referenced.contains(name.apply(object, strategy))))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Returns the objects for which a build of an older version didn't store enough information to find out which item
     * has been generated. The other candidate can be an item which has never been managed by the seed job. The seed
     * references can't tell, because older versions also looked up the paths of all steps with a single strategy.
     */
    private static <T> Set<T> ambiguous(
            GeneratedPathsRunAction<T> previous, Set<T> objects, BiFunction<T, LookupStrategy, String> name) {
        return objects.stream()
                .filter(object -> previous.getPossibleLookupStrategies().stream()
                                .map(strategy -> name.apply(object, strategy))
                                .distinct()
                                .count()
                        > 1)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static <T> Set<String> getFullNames(
            GeneratedPathsRunAction<T> action, BiFunction<T, LookupStrategy, String> name) {
        Set<String> result = new HashSet<>();
        if (action != null) {
            for (T object : action.getModifiedObjects()) {
                for (LookupStrategy strategy : action.getPossibleLookupStrategies()) {
                    result.add(name.apply(object, strategy));
                }
            }
        }
        return result;
    }

    private static BiFunction<GeneratedJob, LookupStrategy, String> jobName(Job<?, ?> seedJob) {
        return (job, strategy) -> {
            Item item = strategy.getItem(seedJob, job.getJobName(), Item.class);
            return item == null ? getFullName(seedJob, job.getJobName(), strategy) : item.getFullName();
        };
    }

    private static BiFunction<GeneratedView, LookupStrategy, String> viewName(Job<?, ?> seedJob) {
        return (view, strategy) -> {
            // A folder is found by any spelling of its path, but the name of a view is case-sensitive.
            ItemGroup<?> parent = strategy.getParent(seedJob, view.getName());
            return parent == null
                    ? getFullName(seedJob, view.getName(), strategy)
                    : StringUtils.stripStart(parent.getFullName() + "/" + FilenameUtils.getName(view.getName()), "/");
        };
    }

    /**
     * Returns the full name for a path that can't be looked up, e.g. because the item or its parent has been deleted.
     */
    private static String getFullName(Job<?, ?> seedJob, String path, LookupStrategy strategy) {
        String fullName = strategy.getFullName(seedJob, path);
        return StringUtils.stripStart(fullName == null ? path : fullName, "/");
    }

    private void previewRemovals(Run<?, ?> run, GeneratedItems generated, DryRun preview) {
        Job<?, ?> seed = run.getParent();
        if (removedJobAction != RemovedJobAction.IGNORE) {
            GeneratedJobsBuildAction applied = run.getAction(GeneratedJobsBuildAction.class);
            GeneratedJobsBuildAction previous = findLastBuildAction(seed, GeneratedJobsAction.class);
            Set<String> referenced = getFullNames(applied, jobName(seed));
            referenced.addAll(getFullNames(
                    new GeneratedJobsBuildAction(generated.getJobs(), getLookupStrategy()), jobName(seed)));
            Set<GeneratedJob> unreferenced = unreferenced(previous, referenced, jobName(seed));
            unreferenced.removeAll(ambiguous(previous, unreferenced, jobName(seed)));
            for (GeneratedJob job : unreferenced) {
                String name = job.getJobName();
                Item item = previous.getLookupStrategy().getItem(seed, name, Item.class);
                if (item != null && !preview.wasRenamed(item)) {
                    preview.report(removedJobAction.name().toLowerCase(java.util.Locale.ROOT) + " item", name);
                }
            }
        }
        if (removedViewAction == RemovedViewAction.DELETE) {
            GeneratedViewsBuildAction applied = run.getAction(GeneratedViewsBuildAction.class);
            GeneratedViewsBuildAction previous = findLastBuildAction(seed, GeneratedViewsAction.class);
            Set<String> referenced = getFullNames(applied, viewName(seed));
            referenced.addAll(getFullNames(
                    new GeneratedViewsBuildAction(generated.getViews(), getLookupStrategy()), viewName(seed)));
            Set<GeneratedView> unreferenced = unreferenced(previous, referenced, viewName(seed));
            unreferenced.removeAll(ambiguous(previous, unreferenced, viewName(seed)));
            for (GeneratedView view : unreferenced) {
                preview.report("delete view", view.getName());
            }
        }
        if (removedConfigFilesAction == RemovedConfigFilesAction.DELETE) {
            GeneratedConfigFilesBuildAction applied = run.getAction(GeneratedConfigFilesBuildAction.class);
            Set<GeneratedConfigFile> previous = extractGeneratedObjects(seed, GeneratedConfigFilesAction.class);
            for (GeneratedConfigFile file : unreferenced(previous, generated.getConfigFiles(), applied)) {
                preview.report("delete config file", file.getId());
            }
        }
    }

    private void addJobAction(Run run, GeneratedObjectsRunAction action) {
        GeneratedObjectsRunAction generatedJobsBuildAction = run.getAction(action.getClass());
        if (generatedJobsBuildAction == null) {
            run.addAction(action);
        } else if (generatedJobsBuildAction instanceof GeneratedPathsRunAction paths) {
            paths.addModifiedObjects(action.getModifiedObjects(), getLookupStrategy());
        } else {
            generatedJobsBuildAction.addModifiedObjects(action.getModifiedObjects());
        }
    }

    /**
     * Uses generatedJobs as existing data, so call before updating generatedJobs.
     */
    private Set<String> updateTemplates(
            Job seedJob, TaskListener listener, Set<GeneratedJob> freshJobs, Set<GeneratedJob> stepJobs)
            throws IOException {
        Set<String> freshTemplates = getTemplates(freshJobs);
        Set<String> existingTemplates = getTemplates(extractGeneratedObjects(seedJob, GeneratedJobsAction.class));
        Set<String> newTemplates = Sets.difference(freshTemplates, existingTemplates);
        Set<String> removedTemplates = Sets.difference(existingTemplates, freshTemplates);

        logItems(listener, "Existing templates", existingTemplates);
        logItems(listener, "New templates", newTemplates);
        logItems(listener, "Unreferenced templates", removedTemplates);

        // Collect information about the templates we loaded
        final String seedJobName = seedJob.getName();
        DescriptorImpl descriptor = Jenkins.get().getDescriptorByType(DescriptorImpl.class);
        boolean descriptorMutated = false;

        // Clean up
        for (String templateName : removedTemplates) {
            Collection<SeedReference> seedJobReferences =
                    descriptor.getTemplateJobMap().get(templateName);
            Collection<SeedReference> matching =
                    Collections2.filter(seedJobReferences, new SeedNamePredicate(seedJobName));
            if (!matching.isEmpty()) {
                seedJobReferences.removeAll(Sets.newHashSet(matching));
                descriptorMutated = true;
            }
        }

        // Ensure we have a reference. Other steps can have another lookup strategy and have added their own templates.
        for (String templateName : getTemplates(stepJobs)) {
            Collection<SeedReference> seedJobReferences =
                    descriptor.getTemplateJobMap().get(templateName);
            Collection<SeedReference> matching =
                    Collections2.filter(seedJobReferences, new SeedNamePredicate(seedJobName));

            AbstractItem templateProject = getLookupStrategy().getItem(seedJob, templateName, AbstractItem.class);
            if (templateProject == null) {
                // The template isn't needed when existing jobs are ignored.
                continue;
            }
            final String digest = Util.getDigestOf(
                    new FileInputStream(templateProject.getConfigFile().getFile()));

            if (matching.size() == 1) {
                // Just update digest
                SeedReference ref = Iterables.get(matching, 0);
                if (!digest.equals(ref.getDigest())) {
                    // the digest is part of the hash code, so replace the reference instead of modifying it
                    seedJobReferences.remove(ref);
                    seedJobReferences.add(new SeedReference(templateName, seedJobName, digest));
                    descriptorMutated = true;
                }
            } else {
                if (matching.size() > 1) {
                    // Not sure how there could be more one, throw it all away and start over
                    seedJobReferences.removeAll(Sets.newHashSet(matching));
                }
                seedJobReferences.add(new SeedReference(templateName, seedJobName, digest));
                descriptorMutated = true;
            }
        }

        if (descriptorMutated) {
            descriptor.save();
        }
        return freshTemplates;
    }

    private void updateGeneratedJobs(
            final Job seedJob, TaskListener listener, Set<GeneratedJob> stepJobs, GeneratedJobsBuildAction action)
            throws IOException, InterruptedException {
        // Update Project
        Set<GeneratedJob> freshJobs = new HashSet<>(action.getModifiedObjects());
        GeneratedJobsBuildAction previous = findLastBuildAction(seedJob, GeneratedJobsAction.class);
        Set<GeneratedJob> generatedJobs = extractGeneratedObjects(seedJob, GeneratedJobsAction.class);
        Set<GeneratedJob> added = Sets.difference(freshJobs, generatedJobs);
        // GeneratedJob equality ignores the template. Keep the current build's instances.
        Set<GeneratedJob> existing = Sets.intersection(freshJobs, generatedJobs);
        Set<GeneratedJob> unreferenced =
                unreferenced(previous, getFullNames(action, jobName(seedJob)), jobName(seedJob));
        Set<GeneratedJob> ambiguous = ambiguous(previous, unreferenced, jobName(seedJob));
        Set<GeneratedJob> removed = new HashSet<>();
        Set<GeneratedJob> disabled = new HashSet<>();
        // Resolve relative names before ordering children ahead of their parent folders.
        Map<Item, GeneratedJob> toShelve =
                new TreeMap<>(Comparator.comparing(Item::getFullName).reversed());

        logItems(listener, "Added items", added);
        logItems(listener, "Existing items", existing);
        logItems(listener, "Unreferenced items", unreferenced);

        // Update unreferenced jobs
        for (GeneratedJob unreferencedJob : Sets.difference(unreferenced, ambiguous)) {
            Item removedItem = previous.getLookupStrategy().getItem(seedJob, unreferencedJob.getJobName(), Item.class);
            if (removedItem != null && removedJobAction != RemovedJobAction.IGNORE) {
                if (removedJobAction == RemovedJobAction.DELETE) {
                    removedItem.delete();
                    removed.add(unreferencedJob);
                } else if (removedJobAction == RemovedJobAction.SHELVE) {
                    toShelve.put(removedItem, unreferencedJob);
                } else if (removedItem instanceof ParameterizedJob<?, ?> project) {
                    project.checkPermission(Item.CONFIGURE);
                    project.makeDisabled(true);
                    disabled.add(unreferencedJob);
                } else if (removedItem instanceof AbstractFolder<?> folder && folder.supportsMakeDisabled()) {
                    folder.checkPermission(Item.CONFIGURE);
                    folder.makeDisabled(true);
                    disabled.add(unreferencedJob);
                }
            }
        }

        if (!toShelve.isEmpty()) {
            try {
                var items = toShelve.keySet().iterator();
                while (items.hasNext()) {
                    JobShelver.shelve(items.next(), listener);
                    items.remove();
                }
            } finally {
                // Keep failed and unprocessed items in the seed's history so a later build can retry.
                action.addModifiedObjects(toShelve.values(), previous.getLookupStrategy());
            }
        }

        // print what happened with unreferenced jobs
        logItems(listener, "Disabled items", disabled);
        logItems(listener, "Removed items", removed);
        if (removedJobAction != RemovedJobAction.IGNORE) {
            logItems(listener, "Items kept because an older version did not store their folder", ambiguous);
        }

        updateGeneratedJobMap(seedJob, stepJobs, unreferenced, previous);
    }

    private void updateGeneratedJobMap(
            Job seedJob,
            Set<GeneratedJob> createdOrUpdatedJobs,
            Set<GeneratedJob> removedJobs,
            GeneratedJobsBuildAction previous)
            throws IOException {
        DescriptorImpl descriptor = Jenkins.get().getDescriptorByType(DescriptorImpl.class);
        boolean descriptorMutated = false;
        Map<String, SeedReference> generatedJobMap = descriptor.getGeneratedJobMap();

        for (GeneratedJob generatedJob : createdOrUpdatedJobs) {
            Item item = getLookupStrategy().getItem(seedJob, generatedJob.getJobName(), Item.class);
            if (item != null) {
                SeedReference newSeedReference = new SeedReference(seedJob.getFullName());
                if (generatedJob.getTemplateName() != null) {
                    Item template = getLookupStrategy().getItem(seedJob, generatedJob.getTemplateName(), Item.class);
                    if (template != null) {
                        newSeedReference.setTemplateJobName(template.getFullName());
                    }
                }
                newSeedReference.setDigest(
                        Util.getDigestOf(Items.getConfigFile(item).getFile()));

                SeedReference oldSeedReference = generatedJobMap.get(item.getFullName());
                if (!newSeedReference.equals(oldSeedReference)) {
                    generatedJobMap.put(item.getFullName(), newSeedReference);
                    descriptorMutated = true;
                }
            }
        }

        for (GeneratedJob removedJob : removedJobs) {
            Set<LookupStrategy> strategies = previous.getPossibleLookupStrategies();
            for (LookupStrategy strategy : strategies) {
                String fullName = jobName(seedJob).apply(removedJob, strategy);
                SeedReference reference = generatedJobMap.get(fullName);
                // One of the candidates can belong to another seed job.
                if (reference != null
                        && (strategies.size() == 1 || seedJob.getFullName().equals(reference.getSeedJobName()))) {
                    generatedJobMap.remove(fullName);
                    descriptorMutated = true;
                }
            }
        }

        if (descriptorMutated) {
            descriptor.save();
        }
    }

    private void updateGeneratedViews(Job seedJob, TaskListener listener, GeneratedViewsBuildAction action)
            throws IOException {
        Set<GeneratedView> freshViews = new HashSet<>(action.getModifiedObjects());
        GeneratedViewsBuildAction previous = findLastBuildAction(seedJob, GeneratedViewsAction.class);
        Set<GeneratedView> generatedViews = extractGeneratedObjects(seedJob, GeneratedViewsAction.class);
        Set<GeneratedView> added = Sets.difference(freshViews, generatedViews);
        Set<GeneratedView> existing = Sets.intersection(generatedViews, freshViews);
        Set<GeneratedView> unreferenced =
                unreferenced(previous, getFullNames(action, viewName(seedJob)), viewName(seedJob));
        Set<GeneratedView> ambiguous = ambiguous(previous, unreferenced, viewName(seedJob));
        Set<GeneratedView> removed = new HashSet<>();

        logItems(listener, "Added views", added);
        logItems(listener, "Existing views", existing);
        logItems(listener, "Unreferenced views", unreferenced);

        // Delete views
        if (removedViewAction == RemovedViewAction.DELETE) {
            for (GeneratedView unreferencedView : Sets.difference(unreferenced, ambiguous)) {
                String viewName = unreferencedView.getName();
                ItemGroup parent = previous.getLookupStrategy().getParent(seedJob, viewName);
                if (parent instanceof ViewGroup) {
                    View view = ((ViewGroup) parent).getView(FilenameUtils.getName(viewName));
                    if (view != null) {
                        view.checkPermission(View.DELETE);
                        ((ViewGroup) parent).deleteView(view);
                        removed.add(unreferencedView);
                    }
                } else if (parent == null) {
                    LOGGER.log(Level.FINE, "Parent ViewGroup seems to have been already deleted");
                } else {
                    LOGGER.log(Level.WARNING, format("Could not delete view within %s", parent.getClass()));
                }
            }
        }

        logItems(listener, "Removed views", removed);
        if (removedViewAction == RemovedViewAction.DELETE) {
            logItems(listener, "Views kept because an older version did not store their folder", ambiguous);
        }
    }

    private void updateGeneratedConfigFiles(
            Job seedJob, TaskListener listener, Set<GeneratedConfigFile> freshConfigFiles) {
        Set<GeneratedConfigFile> generatedConfigFiles =
                extractGeneratedObjects(seedJob, GeneratedConfigFilesAction.class);
        Set<GeneratedConfigFile> added = Sets.difference(freshConfigFiles, generatedConfigFiles);
        Set<GeneratedConfigFile> existing = Sets.intersection(generatedConfigFiles, freshConfigFiles);
        Set<GeneratedConfigFile> unreferenced = Sets.difference(generatedConfigFiles, freshConfigFiles);

        logItems(listener, "Added config files", added);
        logItems(listener, "Existing config files", existing);
        logItems(listener, "Unreferenced config files", unreferenced);

        if (removedConfigFilesAction == RemovedConfigFilesAction.DELETE
                && Jenkins.get().getPluginManager().getPlugin("config-file-provider") != null) {
            GlobalConfigFiles globalConfigFiles = GlobalConfigFiles.get();
            for (GeneratedConfigFile unreferencedConfigFile : unreferenced) {
                Jenkins.get().checkPermission(Jenkins.ADMINISTER);
                globalConfigFiles.remove(unreferencedConfigFile.getId());
            }
        }
    }

    private void updateGeneratedUserContents(
            Job seedJob, TaskListener listener, Set<GeneratedUserContent> freshUserContents) {
        Set<GeneratedUserContent> generatedUserContents =
                extractGeneratedObjects(seedJob, GeneratedUserContentsAction.class);
        Set<GeneratedUserContent> added = Sets.difference(freshUserContents, generatedUserContents);
        Set<GeneratedUserContent> existing = Sets.intersection(generatedUserContents, freshUserContents);
        Set<GeneratedUserContent> unreferenced = Sets.difference(generatedUserContents, freshUserContents);

        logItems(listener, "Adding user content", added);
        logItems(listener, "Existing user content", existing);
        logItems(listener, "Unreferenced user content", unreferenced);
    }

    private static void logItems(TaskListener listener, String message, Collection<?> collection) {
        if (!collection.isEmpty()) {
            listener.getLogger().println(message + ":");
            for (Object item : collection) {
                listener.getLogger().println("    " + item.toString());
            }
        }
    }

    private static Set<String> getTemplates(Collection<GeneratedJob> jobs) {
        Collection<String> templateNames = Collections2.transform(jobs, GeneratedJob::getTemplateName);
        return new LinkedHashSet<>(Collections2.filter(templateNames, Predicates.notNull()));
    }

    private static class SeedNamePredicate implements Predicate<SeedReference> {
        private final String seedJobName;

        SeedNamePredicate(String seedJobName) {
            this.seedJobName = seedJobName;
        }

        @Override
        public boolean apply(SeedReference input) {
            return seedJobName.equals(input.getSeedJobName());
        }
    }
}
