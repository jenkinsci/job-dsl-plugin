job('example') {
    publishers {
        postBuildTask {
            task('BUILD SUCCESSFUL', 'echo Build succeeded')
            task {
                logText('Tests failed', 'OR')
                logText('Build was aborted')
                script('echo Check the build log')
                escalateStatus()
            }
        }
    }
}
