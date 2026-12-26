package javaposse.jobdsl.dsl.helpers.step

import javaposse.jobdsl.dsl.AbstractContext
import javaposse.jobdsl.dsl.JobManagement
import javaposse.jobdsl.dsl.NoDoc

class StepEnvironmentVariableContext extends AbstractContext {
    List<String> props = []
    String propertiesFilePath = ''

    StepEnvironmentVariableContext(JobManagement jobManagement) {
        super(jobManagement)
    }

    /**
     * Adds an environment variable to the build.
     */
    void env(Object key, Object value) {
        props << "${key}=${value}"
    }

    /**
     * Adds environment variables to the build.
     */
    void envs(Map<Object, Object> map) {
        map.entrySet().each {
            env(it.key, it.value)
        }
    }

    /**
     * Adds environment variables from a properties file.
     */
    void propertiesFile(String propertiesFilePath) {
        this.propertiesFilePath = propertiesFilePath
    }

    @NoDoc
    void addInfoToBuilder(Object builder) {
        builder.info {
            addInfoContentToBuilder(builder)
        }
    }

    protected void addInfoContentToBuilder(Object builder) {
        if (propertiesFilePath) {
            builder.propertiesFilePath(propertiesFilePath)
        }
        if (props) {
            List<String> lines = props.collect { StepEnvironmentVariableContext.escapeLineBreaks(it.toString()) }
            builder.propertiesContent(lines.join('\n'))
        }
    }

    private static String escapeLineBreaks(String property) {
        // EnvInject reads one property per line. An unpaired backslash would escape the newline marker.
        property.replaceAll(/(?<!\\)(\\*)(?:\r\n?|\n)/) { String match, String backslashes ->
            backslashes * 2 + '\\n'
        }
    }
}
