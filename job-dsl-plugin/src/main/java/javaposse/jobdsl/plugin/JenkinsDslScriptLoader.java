package javaposse.jobdsl.plugin;

import javaposse.jobdsl.dsl.AbstractDslScriptLoader;
import javaposse.jobdsl.dsl.GeneratedConfigFile;
import javaposse.jobdsl.dsl.GeneratedItems;
import javaposse.jobdsl.dsl.JobManagement;
import javaposse.jobdsl.dsl.ScriptRequest;
import jenkins.model.Jenkins;
import org.jenkinsci.lib.configprovider.model.Config;
import org.jenkinsci.plugins.configfiles.GlobalConfigFiles;

/**
 * @since 1.58
 */
public class JenkinsDslScriptLoader extends AbstractDslScriptLoader<JenkinsJobParent, GeneratedItems> {
    private DryRun dryRun;

    public JenkinsDslScriptLoader(JobManagement jobManagement) {
        super(jobManagement, JenkinsJobParent.class, GeneratedItems.class);
    }

    void setDryRun(DryRun dryRun) {
        this.dryRun = dryRun;
    }

    @Override
    protected void extractGeneratedItems(
            GeneratedItems generatedItems, JenkinsJobParent jobParent, ScriptRequest scriptRequest) {
        super.extractGeneratedItems(generatedItems, jobParent, scriptRequest);

        if (Jenkins.get().getPluginManager().getPlugin("config-file-provider") != null) {
            GlobalConfigFiles globalConfigFiles = GlobalConfigFiles.get();
            for (Object o : jobParent.getReferencedConfigs()) {
                Config config = (Config) o;
                if (!(scriptRequest.getIgnoreExisting() && globalConfigFiles.getById(config.id) != null)) {
                    Jenkins.get().checkPermission(Jenkins.ADMINISTER);
                    if (dryRun == null) {
                        globalConfigFiles.save(config);
                    } else {
                        dryRun.report(
                                globalConfigFiles.getById(config.id) == null
                                        ? "create config file"
                                        : "update config file",
                                config.id);
                    }
                }
                generatedItems.getConfigFiles().add(new GeneratedConfigFile(config.id, config.name));
            }
        }
    }
}
