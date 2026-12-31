When you get a little bit expert in your usage of the Job DSL and Plugin, you might want to try the following Power Moves:

# Run a DSL Script locally
Before you push a new DSL script to Jenkins, it's helpful to run it locally and eyeball the resulting XML. To do this follow these steps:

    curl -O https://repo.jenkins-ci.org/releases/org/jenkins-ci/plugins/job-dsl-core/@version@/job-dsl-core-@version@-jar-with-dependencies.jar
    java -jar job-dsl-core-@version@-jar-with-dependencies.jar sample.groovy

Replace the version number with the version of Job DSL that's installed in Jenkins to get comparable results. If you
already have downloaded the JAR then you can ignore step 1. Use a valid Java identifier for the script name
before the `.groovy` extension. For example, `sample.groovy` works, but `sample.dsl.groovy` contains an extra dot.

What's going on here is that there's a static main method that can run the DSL, you just have to give it a filename. It'll output all the jobs' XML to the current directory. Likewise, if you use "using" (the templates-like feature) it'll look in the current directory for a file with the name of the job appended with ".xml" at the end of it.

By default the current directory is added to the classpath to be able to import classes. When using sub-directories for
scripts, the classpath differs compared to running in Jenkins where the DSL script's directory is added to the
classpath. Add the `-j` command line option to use the same behavior as when running in Jenkins:

    java -jar job-dsl-core-@version@-jar-with-dependencies.jar -j sample.groovy

## Compile a script without running it

Job DSL 1.82 replaced One-JAR with a Maven assembly. The `one-jar.main.class` system property no longer selects
the main class. With `java -jar`, the Job DSL runner treats compiler options such as `--help` as script filenames.

To run the bundled Groovy compiler, put the JAR on the classpath and specify the compiler's main class.
The first command lists the options. The second writes the compiled classes to the `classes` directory.

    java -cp job-dsl-core-@version@-jar-with-dependencies.jar org.codehaus.groovy.tools.FileSystemCompiler --help
    java -cp job-dsl-core-@version@-jar-with-dependencies.jar org.codehaus.groovy.tools.FileSystemCompiler -d classes sample.groovy

Compilation alone does not generate job XML or check that the DSL methods are available in Jenkins.

# Create missing jobs at startup

Use [Configuration as Code](JCasC) to create or update jobs whenever Jenkins applies its configuration.
To create missing jobs at startup and preserve later edits in the UI, use a
[Groovy init hook](https://www.jenkins.io/doc/book/managing/groovy-hook-scripts/#post-initialization-script-init-hook)
with the Job DSL plugin.

The hook runs with full access to the controller. Only trusted administrators should be able to change
the hook, the DSL script and their directories.

Save the following Job DSL script as `$JENKINS_HOME/job-dsl/startup.groovy` on the controller.

```groovy
freeStyleJob('welcome') {
    description('Created at Jenkins startup')
}
```

Save the hook as `$JENKINS_HOME/init.groovy.d/10-job-dsl.groovy`. Keep the DSL script outside
`init.groovy.d` so Jenkins does not also run it as a hook.

```groovy
import javaposse.jobdsl.dsl.ScriptRequest
import javaposse.jobdsl.plugin.JenkinsDslScriptLoader
import javaposse.jobdsl.plugin.JenkinsJobManagement
import jenkins.model.Jenkins

def directory = new File(Jenkins.get().rootDir, 'job-dsl')
def script = new File(directory, 'startup.groovy')
def management = new JenkinsJobManagement(System.out, [:], directory)
management.setFailOnMissingPlugin(true)

def ignoreExisting = true
def request = new ScriptRequest(script.getText('UTF-8'), directory.toURI().toURL(), ignoreExisting)
new JenkinsDslScriptLoader(management).runScripts([request])
```

The hook runs on every startup. With `ignoreExisting` set to `true`, editing the description of
`welcome` in Jenkins and restarting preserves your edit. Deleting the job and restarting creates it again.

If you build on the [official Jenkins Docker image](https://github.com/jenkinsci/docker#installing-more-tools),
you can place both files under `/usr/share/jenkins/ref/` in your image. Keep the same `job-dsl/` and
`init.groovy.d/` subdirectories so the files reach the expected paths in a new Jenkins home.

# Access the Jenkins Environment Variables
To access the Jenkins Environment variables (such as BUILD_NUMBER) from within DSL scripts just wrap them in '${}'. E.g.:

`println " BUILD_NUMBER = ${BUILD_NUMBER}"`

Some of the available variables are as follows:

* BUILD_CAUSE
* BUILD_CAUSE_USERIDCAUSE
* BUILD_ID
* BUILD_NUMBER
* BUILD_TAG
* EXECUTOR_NUMBER
* HOME
* HUDSON_HOME
* HUDSON_SERVER_COOKIE
* JENKINS_HOME
* JENKINS_SERVER_COOKIE
* JOB_NAME
* LANG
* LOGNAME
* NODE_LABELS
* NODE_NAME
* OLDPWD
* PWD
* SHELL
* TERM
* TMPDIR
* USER

[Original  discussion on the newsgroup](https://groups.google.com/d/msg/job-dsl-plugin/ArgUBsLgumo/v77k5G6fllkJ)

# Parameterized Seed Job

Build parameters are exposed as environment variables in Jenkins. A seed job build parameter named `FOO` is available as
`FOO` variable in the DSL scripts. See the section about environment variables above.

# Reading Files from your Job Workspace
The job you create could be running on Jenkins agent, while the plugin runs on Jenkins master. Which means you shouldn't directly reference files on filesystem, since we're in a distributed system. The good news is that we added a method to help with this. See the docs for "Reading Files from Workspace" on https://github.com/jenkinsci/job-dsl-plugin/wiki/Job-DSL-Commands

[Original  discussion on the newsgroup](https://groups.google.com/forum/#!msg/job-dsl-plugin/wjrHEI7BLx8/zxW7j7xcWOcJ)

# Let a team choose which artifacts to archive

Suppose a team needs to choose between test reports and JARs. An administrator maintains the build steps
in a freestyle job named `app-template` with no artifact archiver. The team commits a file named
`archive.txt` containing one word, `reports` or `jars`.

Keep the seed job, template and generated job configuration under administrator control. Copy only
`archive.txt` into a clean seed workspace. Job DSL can load Groovy classes from the workspace, so keep
the team's scripts and helper classes out of it.

In the seed job's _Process Job DSLs_ build step, select _Use the provided DSL script_ and
_Use Groovy Sandbox_. Follow the [sandbox setup instructions](Script-Security#groovy-sandboxing) to run
the seed as a user who can read the workspace and template configuration and create and update `app`.

```groovy
def patterns = [reports: 'build/reports/**', jars: 'build/libs/*.jar']
def choice = readFileFromWorkspace('archive.txt').trim()
def pattern = patterns[choice]
if (!pattern) {
    throw new Exception('archive.txt must contain reports or jars')
}

freeStyleJob('app') {
    using('app-template')
    publishers {
        archiveArtifacts(pattern)
    }
}
```

Run the seed with `reports`, then change the file to `jars` and run it again. The archive pattern in
`app` changes from `build/reports/**` to `build/libs/*.jar`. A missing file or any other value, even
an archive pattern such as `**/*`, fails the seed before it creates or updates `app`.

# Understanding config.xml Generation - Multiple Calls to the Same Command
Knowing when to overwrite or append to the XML is a fundamental problem with our approach. In the beginning of the project we though to append always, but we quickly learned that it takes a lot more work to intelligently append. We then took the approach to append when possible and easy, otherwise just overwrite.  Since then many users have found themselves just building up jobs from scratch and not worrying about existing values in templates, essentially taking a "we leave you alone if you leave us alone" approach.

I'd be interested in hearing from the community how often templates are used (aka using() syntax) and if the manipulations are additive (adding to exist structures) or constructive (creating new structures).

Users should also note that we're pretty bad about multiple calls being made in your DSL script to the same command, and we could be better. E.g. calling environmentVariables multiple times would leave the result of the last call as the winner. An alternative to this would be to defer its creation, accumulating the vars as we went. Once again, that takes more work and its something we can add later if needed. We should also document this better. So, if people see one behavior or other, please add it to the docs or bring it to our attention.

[Original  discussion on the newsgroup](https://groups.google.com/forum/#!msg/job-dsl-plugin/5YGgR8px7gE/fP6AL71BUrkJ)

# Have Multiple SVN Locations
If you want more than one SVN location in your SCM block:
```groovy
scm {
  svn('http://svn-mirror.xxx.lan/svn/internal/zzz/trunk', 'trunk') {
    it / locations << 'hudson.scm.SubversionSCM_-ModuleLocation' {
      remote 'http://svn-mirror.xxx.lan/svn/zzz/trunk'
      local 'trunk/community'
    }
  }
}
```

[Original  discussion on the newsgroup](https://groups.google.com/forum/#!msg/job-dsl-plugin/EWCaCYJgfsE/X_5ci3AX4pAJ)

# Using Libraries

Libraries can be used in a Job DSL script by adding them to the _Additional classpath_ option in the _Process Job DSLs_
build step. The library's JAR files must be available in the workspace of the seed job. For libraries without transitive
dependencies this can be achieved by using the _Artifact Resolver_ build step of the
[Repository Connector Plugin](https://plugins.jenkins.io/repository-connector/) prior to the
_Process Job DSLs_ build step. For more complex setups, an extra [Gradle](http://www.gradle.org/) build step
([Gradle Plugin](https://plugins.jenkins.io/gradle/)) can be used.

For example, to use [Kohsuke's GitHub API](http://github-api.kohsuke.org/), the following `build.gradle` will copy all
necessary libraries to a `lib` directory:

```groovy
defaultTasks 'libs'

repositories {
    jcenter()
}

configurations {
    libs
}

dependencies {
    libs 'org.kohsuke:github-api:1.70'
}

task clean(type: Delete) {
    delete 'lib'
}

task libs(type: Copy) {
    into 'lib'
    from configurations.libs
}

task wrapper(type: Wrapper) {
    gradleVersion = '2.2.1'
}
```

The _Additional classpath_ option in the _Process Job DSLs_ build step must be set to `lib/*.jar` to pick up all
libraries. And then the library can be used in a Job DSL script:

```groovy
import org.kohsuke.github.GitHub

def gh = GitHub.connectAnonymously()
gh.getOrganization('jenkinsci').listRepositories().each { repo ->
    job(repo.name) {
        scm {
            gitHub(repo.fullName)
        }
        steps {
            // ...
        }
    }
}
```

# List the Files in a Jenkins Jobs Workspace
Sometimes you want your DSL script to be able to grab a list of the files in the workspace.  Use the Hudson API to achieve this:

```groovy
hudson.FilePath workspace = hudson.model.Executor.currentExecutor().getCurrentWorkspace()
```

# Change the name of the root node
If you don't want the output job config.xml to start with a "project" node, you can use this little hack:

```groovy
configure { project ->
    project.name = 'com.cloudbees.plugins.flow.BuildFlow'
}
```
But note, this will only work if the BuildFlow project type uses the same sub-elements as the free style project type. If this is not the case, you need to modify the root node further and things will get even uglier. (Hint, you can use configure)

# Use DSL scripts in a Gradle project

Gradle provides a way to build and test your scripts and supporting classes. See
[Job DSL Gradle Example](https://github.com/sheehan/job-dsl-gradle-example) or
[Job DSL Sample](https://github.com/unguiculus/job-dsl-sample) for an example.

# Use Job DSL in Pipeline scripts

Starting with version 1.48, the Job DSL build step can be used in
[Pipeline](https://github.com/jenkinsci/pipeline-plugin) scripts (e.g. in `Jenkinsfile`). In version 1.49 Pipeline
support has been improved by enabling a more concise syntax when using _Pipeline: Groovy_ 2.10 or later.

Pipeline syntax with version 1.49 and _Pipeline: Groovy_ 2.10 or later:

```groovy
node {
    jobDsl scriptText: 'job("example-2")'

    jobDsl targets: ['jobs/projectA/*.groovy', 'jobs/common.groovy'].join('\n'),
           removedJobAction: 'DELETE',
           removedViewAction: 'DELETE',
           lookupStrategy: 'SEED_JOB',
           additionalClasspath: ['libA.jar', 'libB.jar'].join('\n'),
           additionalParameters: [message: 'Hello from pipeline', credentials: 'SECRET']
}
```

Pipeline syntax with version 1.48 or _Pipeline: Groovy_ 2.9 and older:

```groovy
node {
    step([
        $class: 'ExecuteDslScripts',
        scriptText: 'job("example-2")'
    ])
    step([
        $class: 'ExecuteDslScripts',
        targets: ['jobs/projectA/*.groovy', 'jobs/common.groovy'].join('\n'),
        removedJobAction: 'DELETE',
        removedViewAction: 'DELETE',
        lookupStrategy: 'SEED_JOB',
        additionalClasspath: ['libA.jar', 'libB.jar'].join('\n'),
        additionalParameters: [message: 'Hello from pipeline', credentials: 'SECRET']
    ])
}
```

Options:
* `targets`: optional, specifies Job DSL script files to execute, newline separated list of file names relative
             to the workspace
* `scriptText`: optional, specifies an inline Job DSL script
* `ignoreMissingFiles`: optional, defaults to `false`, set to `true` to ignore missing files or empty wildcards in
                        `targets`
* `ignoreExisting` defaults to `false`. Set it to `true` to create only missing jobs and views. For example, if
  `listView('team')` targets an existing view of a different type, Jenkins keeps the original view.
* `dryRun` defaults to `false`. Set it to `true` to preview changes in the build log without applying them or replacing
  the last list of generated items. The scripts and plugin extensions still run. Use the `DRY_RUN` script variable
  to guard side effects such as calls to external services.
* `removedJobAction` defaults to `'IGNORE'`. Choose `'DISABLE'`, `'DELETE'` or `'SHELVE'` for jobs that the seed
  stops generating. Shelving requires the [Shelve Project plugin](https://plugins.jenkins.io/shelve-project-plugin/)
  version `3.3196.v0052de37a_8d3` or later.
* `removedViewAction`: optional, set to `'DELETE'` to delete views that have been removed from Job DSL scripts, defaults
                       to `'IGNORE'`
* `removedConfigFilesAction`: optional, set to `'DELETE'` to delete config files that have been removed from Job DSL
                              scripts, defaults to `'IGNORE'`
* `lookupStrategy`: optional, when set to `'SEED_JOB'` job names will be interpreted as relative to the pipeline job,
                    defaults to `'JENKINS_ROOT` which will treat all job names as absolute
* `additionalClasspath`: optional, newline separated list of additional classpath entries for Job DSL scripts, file
                         names must be relative to the workspace; this option will be ignored when script security for
                         Job DSL is enabled on the "Configure Global Security" page
* `additionalParameters`: optional map which defines global variables accessible in Job DSL scripts
* `sandbox`: optional, defaults to `false`, if `false` the DSL script needs to be approved by an administrator; set to
             `true` to run the DSL scripts in a sandbox with limited abilities (see [[Script Security]]); this option
              will be ignored when script security for Job DSL is disabled on the "Configure Global Security" page

> **When a Pipeline runs several Job DSL steps in sequence, leave all removal actions at `'IGNORE'` until the last
> step.** Each step only knows about the items generated so far. An earlier step could delete a job that a later
> step recreates, losing its build history. See [JENKINS-44142](https://issue-redirect.jenkins.io/browse/JENKINS-44142).

The seed compares jobs generated in this build with the last completed build that recorded generated jobs.
For example, if a seed stops generating a job and disables it, that job drops out of the recorded list.
Switching to `'DELETE'` on the next run leaves the job disabled, even if it still appears in the seed's
Generated Items history.
