package javaposse.jobdsl.plugin;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import io.jenkins.plugins.casc.ConfigurationAsCode;
import io.jenkins.plugins.casc.ConfiguratorException;
import io.jenkins.plugins.casc.misc.ConfiguredWithCode;
import io.jenkins.plugins.casc.misc.JenkinsConfiguredWithCodeRule;
import java.io.File;
import java.nio.file.Files;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

@SuppressWarnings("NewClassNamingConvention")
public class ConfigurationAsCodeSpec {

    @ClassRule
    @ConfiguredWithCode("ConfigurationAsCodeTest.yaml")
    public static JenkinsConfiguredWithCodeRule j = new JenkinsConfiguredWithCodeRule();

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void configure_seed_job() {
        assertNotNull(j.jenkins.getItem("testJob1"));
        assertNotNull(j.jenkins.getItem("testJob2"));
        assertNotNull(j.jenkins.getItem("testJob3"));
        assertNotNull(j.jenkins.getItem("testJob4"));
    }

    @Test
    public void fail_without_configured_classpath() throws Exception {
        ConfiguratorException e = assertConfigureFails("""
                        jobs:
                          - file: ./src/test/resources/javaposse/jobdsl/plugin/testjob-with-classpath.groovy
                        """);
        Throwable cause = e.getCause();
        while (cause != null && cause.getCause() != null) {
            cause = cause.getCause();
        }
        assertNotNull(cause);
        assertThat(cause.getMessage(), containsString("unable to resolve class javaposse.JenkinsUtils"));
    }

    @Test
    public void fail_with_missing_script_source() throws Exception {
        ConfiguratorException e = assertConfigureFails("""
                                    jobs:
                                      - classpath:
                                          - ./test-resources/jobdsl/shared
                                    """);
        assertThat(e.getMessage(), containsString("Job definition must contain exactly one script source"));
    }

    @Test
    public void fail_with_multiple_script_sources() throws Exception {
        ConfiguratorException e = assertConfigureFails("""
                    jobs:
                      - script: job('a') {}
                        file: ./src/test/resources/javaposse/jobdsl/plugin/testjob.groovy
                    """);
        assertThat(e.getMessage(), containsString("Job definition must contain exactly one script source"));
    }

    @Test
    public void fail_with_invalid_script_source_key() throws Exception {
        ConfiguratorException e = assertConfigureFails("""
                    jobs:
                      - unknown: value
                    """);
        assertThat(e.getMessage(), containsString("Failed to retrieve job-dsl script"));
    }

    @Test
    public void expand_env_var_in_file_path_without_classpath() throws Exception {
        File scriptFile = tempFolder.newFile("probe-file.groovy");
        Files.writeString(scriptFile.toPath(), "job('probe-file') {}\n");
        assertNull(j.jenkins.getItem("probe-file"));

        System.setProperty("JD_PROBE_PATH", scriptFile.getAbsolutePath());
        try {
            configureYaml("""
                            jobs:
                              - file: '${JD_PROBE_PATH}'
                            """);
            assertNotNull(j.jenkins.getItem("probe-file"));
        } finally {
            System.clearProperty("JD_PROBE_PATH");
        }
    }

    @Test
    public void expand_env_var_in_inline_script() throws Exception {
        assertNull(j.jenkins.getItem("probe-inline"));

        System.setProperty("JD_PROBE_NAME", "probe-inline");
        try {
            configureYaml("""
                            jobs:
                              - script: "job('${JD_PROBE_NAME}') {}"
                            """);
            assertNotNull(j.jenkins.getItem("probe-inline"));
            assertNull(j.jenkins.getItem("${JD_PROBE_NAME}"));
        } finally {
            System.clearProperty("JD_PROBE_NAME");
        }
    }

    private void configureYaml(String yaml) throws Exception {
        File yamlFile = tempFolder.newFile("jcasc.yaml");
        Files.writeString(yamlFile.toPath(), yaml);
        ConfigurationAsCode.get().configure(yamlFile.toURI().toString());
    }

    private ConfiguratorException assertConfigureFails(String yaml) throws Exception {
        File yamlFile = tempFolder.newFile("jcasc.yaml");
        Files.writeString(yamlFile.toPath(), yaml);
        return assertThrows(
                ConfiguratorException.class,
                () -> ConfigurationAsCode.get().configure(yamlFile.toURI().toString()));
    }
}
