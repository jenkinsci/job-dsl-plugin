package javaposse.jobdsl.dsl

class FileJobManagement extends MockJobManagement {
    /**
     * Root of where to look for and write out job and view config files
     */
    File root

    /**
     * Extension to append to job name when looking at the filesystem
     */
    String ext = '.xml'

    FileJobManagement(File root) {
        this.root = root
    }

    String getConfig(String jobName) throws JobConfigurationNotFoundException {
        if (jobName.isEmpty()) {
            return '''
<project>
  <actions/>
  <description/>
  <keepDependencies>false</keepDependencies>
  <properties/>
</project>'''
        }

        try {
            new File(root, jobName + ext).text
        } catch (IOException ignored) {
            throw new JobConfigurationNotFoundException(jobName)
        }
    }

    @Override
    boolean createOrUpdateConfig(Item item, boolean ignoreExisting) throws NameNotProvidedException {
        String jobName = item.name
        validateNameArg(jobName)

        writeConfig(jobName, ignoreExisting) { item.xml }
    }

    @Override
    void createOrUpdateView(String viewName, String config, boolean ignoreExisting) {
        validateUpdateArgs(viewName, config)

        writeConfig(viewName, ignoreExisting) { config }
    }

    private boolean writeConfig(String name, boolean ignoreExisting, Closure<String> config) {
        File file = new File(root, name + ext)
        if (ignoreExisting && file.isFile()) {
            return false
        }

        file.parentFile.mkdirs()
        file.write(config.call())
        true
    }

    InputStream streamFileInWorkspace(String filePath) {
        new FileInputStream(new File(root, filePath))
    }

    @Override
    String readFileInWorkspace(String filePath) {
        new File(root, filePath).text
    }
}
