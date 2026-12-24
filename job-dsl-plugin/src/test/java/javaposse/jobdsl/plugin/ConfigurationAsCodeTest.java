package javaposse.jobdsl.plugin;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

import io.jenkins.plugins.casc.ConfigurationAsCode;
import io.jenkins.plugins.casc.ConfiguratorException;
import io.jenkins.plugins.casc.misc.ConfiguredWithCode;
import io.jenkins.plugins.casc.misc.JenkinsConfiguredWithCodeRule;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ConfigurationAsCodeTest {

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
        ConfiguratorException e = configureYaml(
                "jobs:\n"
                        + "  - file: ./src/test/resources/javaposse/jobdsl/plugin/testjob-with-classpath.groovy\n");
        Throwable cause = e.getCause();
        while (cause != null && cause.getCause() != null) {
            cause = cause.getCause();
        }
        assertNotNull(cause);
        assertThat(cause.getMessage(), containsString("unable to resolve class javaposse.JenkinsUtils"));
    }

    @Test
    public void fail_with_missing_script_source() throws Exception {
        ConfiguratorException e = configureYaml(
                "jobs:\n"
                        + "  - classpath:\n"
                        + "      - ./test-resources/jobdsl/shared\n");
        assertThat(e.getMessage(), containsString("Job definition must contain exactly one script source"));
    }

    @Test
    public void fail_with_multiple_script_sources() throws Exception {
        ConfiguratorException e = configureYaml(
                "jobs:\n"
                        + "  - script: job('a') {}\n"
                        + "    file: ./src/test/resources/javaposse/jobdsl/plugin/testjob.groovy\n");
        assertThat(e.getMessage(), containsString("Job definition must contain exactly one script source"));
    }

    @Test
    public void fail_with_invalid_script_source_key() throws Exception {
        ConfiguratorException e = configureYaml(
                "jobs:\n"
                        + "  - unknown: value\n");
        assertThat(e.getMessage(), containsString("Failed to retrieve job-dsl script"));
    }

    private ConfiguratorException configureYaml(String yaml) throws Exception {
        File yamlFile = tempFolder.newFile("jcasc.yaml");
        Files.write(yamlFile.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        return assertThrows(
                ConfiguratorException.class,
                () -> ConfigurationAsCode.get().configure(yamlFile.toURI().toString()));
    }
}
