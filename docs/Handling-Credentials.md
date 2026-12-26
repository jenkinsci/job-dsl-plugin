A seed job runs the Job DSL script and saves the configuration of the jobs it generates. Each generated
job has its own build environment. Choose the credential according to which job needs it.

* If the seed job checks out DSL scripts from a private repository, configure the checkout on the seed job.
* If a generated job needs a token to run a command, bind the token in the generated job.

Store secrets in [Jenkins credentials](https://www.jenkins.io/doc/book/using/using-credentials/).
Use credential IDs in the DSL script. Hard-coding a secret in the script exposes it to anyone who can
read the script or its history.

## The Credentials Plugin

When a plugin accepts a credential ID, give it the ID of a credential of the type it expects. For example,
the [Git plugin](https://plugins.jenkins.io/git/) uses an **SSH Username with private key** credential
for an SSH checkout.

This example defines a seed job. Use the SSH URL and branch of your DSL repository and replace
`job-definitions-key` with the ID of a credential available to the seed job.

```groovy
freeStyleJob('seed') {
    scm {
        git {
            remote {
                url('git@github.com:example/job-definitions.git')
                credentials('job-definitions-key')
            }
            branch('*/main')
        }
    }
    steps {
        dsl {
            external('jobs/*.groovy')
        }
    }
}
```

The Git plugin uses the key to check out the repository before Job DSL reads `jobs/*.groovy`.
The DSL scripts do not need the private key. The generated jobs do not inherit the seed job's checkout.

## Build Variables

For a build step that reads an environment variable, use the
[Credentials Binding plugin](https://plugins.jenkins.io/credentials-binding/) in the job that runs the step.

For example, save the following script as `jobs/listReleases.groovy` in the repository above.
Use the ID of a **Secret text** credential available to `list-releases` in place of `release-reader`.
This example assumes the [GitHub CLI](https://cli.github.com/manual/gh_help_environment) is installed on
a Unix agent. Replace `example/project` with a repository whose releases the token can read.

```groovy
freeStyleJob('list-releases') {
    wrappers {
        credentialsBinding {
            string('GH_TOKEN', 'release-reader')
        }
    }
    steps {
        shell('gh release list --repo example/project')
    }
}
```

When the seed runs, it saves the variable name `GH_TOKEN` and the credential ID `release-reader` in
the generated job's configuration. When `list-releases` runs, Credentials Binding sets `GH_TOKEN`
and the GitHub CLI reads it from the environment.

For a **Username with password** credential, use `usernamePassword('USER_NAME', 'PASSWORD', 'service-login')`
inside `credentialsBinding` to set two variables. The last argument is the credential ID.

A [build variable](User-Power-Moves#access-the-jenkins-environment-variables) bound on the seed job
is available to the DSL script. Inserting its value into a shell command or a
[configure block](The-Configure-Block) can save the secret in the generated job's `config.xml`.
Keep secrets out of the script and build logs, and only run trusted steps with access to them.

### SSH private keys

To bind an SSH private key in a freestyle job, use `sshUserPrivateKey` inside `credentialsBinding`.
The [Credentials Binding Plugin](https://plugins.jenkins.io/credentials-binding/) provides this method through
the [Dynamic DSL](https://github.com/jenkinsci/job-dsl-plugin/wiki/Dynamic-DSL). Look for it in the API Viewer
on your Jenkins instance. The public API Viewer only lists built-in methods.

    job('deploy') {
        wrappers {
            credentialsBinding {
                sshUserPrivateKey {
                    credentialsId('deploy-key')
                    keyFileVariable('SSH_KEY_FILE')
                    usernameVariable('SSH_USER')
                    passphraseVariable('SSH_PASSPHRASE')
                }
            }
        }
    }

Replace `deploy-key` with the ID of an **SSH Username with private key** credential. During the build,
`SSH_KEY_FILE` holds the path to a temporary file containing the private key. Omit `usernameVariable` and
`passphraseVariable` if the job only needs the key file.
