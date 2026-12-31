package javaposse.jobdsl.plugin

import com.cloudbees.hudson.plugins.folder.Folder
import hudson.model.AllView
import hudson.model.FreeStyleProject
import javaposse.jobdsl.plugin.actions.GeneratedJobsBuildAction
import javaposse.jobdsl.plugin.actions.GeneratedViewsBuildAction
import org.jenkinsci.plugins.configfiles.GlobalConfigFiles
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition
import org.jenkinsci.plugins.workflow.job.WorkflowJob
import org.junit.Rule
import org.jvnet.hudson.test.JenkinsRule
import spock.lang.Specification

import static hudson.model.Result.FAILURE

class DryRunSpec extends Specification {
    @Rule
    public JenkinsRule rule = new JenkinsRule()

    def 'a dry run resolves proposed items without creating items, views, files or builds'() {
        given:
        Folder folder = rule.jenkins.createProject(Folder, 'team')
        FreeStyleProject seed = folder.createProject(FreeStyleProject, 'seed')
        def descriptor = rule.jenkins.getDescriptorByType(DescriptorImpl)
        def step = new ExecuteDslScripts(scriptText: '''
            assert DRY_RUN == true
            folder('apps')
            job('apps/base') { description('private job description') }
            job('apps/copy') {
                using('/team/apps/base')
                wrappers {
                    configFiles {
                        file('proposed') { variable('CONFIG_FILE') }
                    }
                }
            }
            listView('apps/all-jobs') { jobs { name('apps/copy') } }
            queue('apps/copy')
            configFiles {
                customConfig {
                    id('proposed')
                    name('Example')
                    comment('Preview')
                    content('private file content')
                }
            }
            userContent('preview.txt', new ByteArrayInputStream('test'.bytes))
        ''', dryRun: true, lookupStrategy: LookupStrategy.SEED_JOB)
        seed.buildersList.add(step)

        when:
        def build = rule.buildAndAssertSuccess(seed)

        then:
        rule.assertLogContains('Would create item apps/base', build)
        rule.assertLogContains('Would create item apps/copy', build)
        rule.assertLogContains('Would create view apps/all-jobs', build)
        rule.assertLogContains('Would queue apps/copy', build)
        rule.assertLogContains('Would create config file proposed', build)
        rule.assertLogContains('Would write user content preview.txt', build)
        rule.assertLogNotContains('private job description', build)
        rule.assertLogNotContains('private file content', build)
        !folder.getItem('apps')
        !GlobalConfigFiles.get().getById('proposed')
        !rule.jenkins.rootPath.child('userContent/preview.txt').exists()
        rule.jenkins.queue.empty
        !build.getAction(GeneratedJobsBuildAction)
        !build.getAction(GeneratedViewsBuildAction)
        descriptor.generatedJobMap.isEmpty()
        descriptor.templateJobMap.isEmpty()
    }

    def 'a dry run with ignoreExisting reports only missing views'() {
        given:
        rule.jenkins.addView(new AllView('existing'))
        def seed = rule.createFreeStyleProject('seed')
        seed.buildersList.add(new ExecuteDslScripts(scriptText: '''
            listView('existing')
            listView('missing')
        ''', ignoreExisting: true, dryRun: true))

        when:
        def build = rule.buildAndAssertSuccess(seed)

        then:
        rule.assertLogNotContains('Would replace view existing', build)
        rule.assertLogContains('Would create view missing', build)
    }

    def 'a dry run preserves the last real build for removal and template tracking'() {
        given:
        def seed = rule.createFreeStyleProject('seed')
        rule.createFreeStyleProject('base')
        def step = new ExecuteDslScripts(scriptText: """
            job('kept') { using('base') }
            job('old')
            job('rename-me')
            listView('old-view')
        """, removedJobAction: RemovedJobAction.DELETE, removedViewAction: RemovedViewAction.DELETE)
        seed.buildersList.add(step)
        rule.buildAndAssertSuccess(seed)
        def descriptor = rule.jenkins.getDescriptorByType(DescriptorImpl)
        def jobs = new HashMap(descriptor.generatedJobMap)
        def references = descriptor.templateJobMap.entries().toList()
        def kept = rule.jenkins.getItem('kept')
        String original = kept.configFile.asString()

        when:
        step.dryRun = true
        step.scriptText = """
            job('kept') { description('private change') }
            job('renamed') { previousNames('rename-me') }
            queue('kept')
        """
        def preview = rule.buildAndAssertSuccess(seed)

        then:
        rule.assertLogContains('Would update item kept', preview)
        rule.assertLogContains('Would rename rename-me to renamed', preview)
        rule.assertLogContains('Would delete item old', preview)
        rule.assertLogContains('Would delete view old-view', preview)
        rule.assertLogContains('Would queue kept', preview)
        rule.assertLogNotContains('Would delete item rename-me', preview)
        !kept.inQueue
        !kept.lastBuild
        rule.assertLogNotContains('private change', preview)
        kept.configFile.asString() == original
        rule.jenkins.getItem('rename-me')
        !rule.jenkins.getItem('renamed')
        rule.jenkins.getItem('old')
        rule.jenkins.getView('old-view')
        descriptor.generatedJobMap == jobs
        descriptor.templateJobMap.entries().toList() == references

        when:
        step.dryRun = false
        step.scriptText = "job('kept')"
        rule.buildAndAssertSuccess(seed)

        then:
        !rule.jenkins.getItem('old')
        !rule.jenkins.getView('old-view')
        descriptor.templateJobMap.isEmpty()
    }

    def 'a dry run does not report removals when only the spelling of a path changes to #prefix'() {
        given:
        Folder folder = rule.jenkins.createProject(Folder, 'team')
        FreeStyleProject seed = folder.createProject(FreeStyleProject, 'seed')
        def step = new ExecuteDslScripts(
                scriptText: "job('app')\nlistView('apps')",
                lookupStrategy: LookupStrategy.SEED_JOB,
                removedJobAction: RemovedJobAction.DELETE,
                removedViewAction: RemovedViewAction.DELETE
        )
        seed.buildersList.add(step)
        rule.buildAndAssertSuccess(seed)

        when:
        step.dryRun = true
        step.scriptText = "job('${prefix}/app')\nlistView('${prefix}/apps')"
        def preview = rule.buildAndAssertSuccess(seed)

        then:
        rule.assertLogContains("Would update view ${prefix}/apps", preview)
        rule.assertLogNotContains('Would delete', preview)

        where:
        prefix << ['/team', '//team', '/TEAM', '/team/', '../team']
    }

    def 'a dry run reports the removal of a view when the case of its own name changes'() {
        given:
        FreeStyleProject seed = rule.createFreeStyleProject('seed')
        def step = new ExecuteDslScripts(
                scriptText: "listView('apps')",
                removedViewAction: RemovedViewAction.DELETE
        )
        seed.buildersList.add(step)
        rule.buildAndAssertSuccess(seed)

        when:
        step.dryRun = true
        step.scriptText = "listView('APPS')"
        def preview = rule.buildAndAssertSuccess(seed)

        then:
        rule.assertLogContains('Would create view APPS', preview)
        rule.assertLogContains('Would delete view apps', preview)
    }

    def 'a dry run still fails on invalid templates and missing folders'() {
        given:
        def seed = rule.createFreeStyleProject('seed')
        def step = new ExecuteDslScripts(scriptText: "job('a') { using('missing') }", dryRun: true)
        seed.buildersList.add(step)

        when:
        def build = seed.scheduleBuild2(0).get()

        then:
        build.result == FAILURE
        rule.assertLogContains('The template job with name missing does not exist', build)
        !rule.jenkins.getItem('a')

        when:
        step.scriptText = "job('missing/a')"
        def next = seed.scheduleBuild2(0).get()

        then:
        next.result == FAILURE
        !rule.jenkins.getItem('missing')

        when:
        step.scriptText = "job('invalid') {"
        def invalid = seed.scheduleBuild2(0).get()

        then:
        invalid.result == FAILURE
        !rule.jenkins.getItem('invalid')
    }

    def 'dry runs leave existing views and managed files intact'() {
        given:
        def seed = rule.createFreeStyleProject('seed')
        def step = new ExecuteDslScripts(scriptText: """
            listView('kept-view') { description('before') }
            configFiles {
                customConfig {
                    id('one')
                    name('Example')
                    comment('Test')
                    content('before')
                }
            }
        """, removedConfigFilesAction: RemovedConfigFilesAction.DELETE)
        seed.buildersList.add(step)
        rule.buildAndAssertSuccess(seed)

        when:
        step.dryRun = true
        step.scriptText = step.scriptText.replace('before', 'after')
        def first = rule.buildAndAssertSuccess(seed)

        then:
        rule.assertLogContains('Would update view kept-view', first)
        rule.assertLogContains('Would update config file one', first)
        rule.jenkins.getView('kept-view').description == 'before'
        GlobalConfigFiles.get().getById('one').content == 'before'

        when:
        step.scriptText = "job('other')"
        def second = rule.buildAndAssertSuccess(seed)

        then:
        rule.assertLogContains('Would delete config file one', second)
        GlobalConfigFiles.get().getById('one').content == 'before'
    }

    def 'Pipeline can preview a job and apply it in a later step'() {
        given:
        WorkflowJob seed = rule.jenkins.createProject(WorkflowJob, 'seed')
        seed.definition = new CpsFlowDefinition("""
            node {
                jobDsl dryRun: true, scriptText: "assert DRY_RUN; job('preview')"
                jobDsl scriptText: "assert !DRY_RUN; job('real')"
                jobDsl dryRun: true, removedJobAction: 'DELETE', scriptText: "job('later-preview')"
            }
        """, true)

        when:
        def build = rule.buildAndAssertSuccess(seed)

        then:
        rule.assertLogContains('Would create item preview', build)
        !rule.jenkins.getItem('preview')
        rule.jenkins.getItem('real')
        build.getAction(GeneratedJobsBuildAction).modifiedObjects*.jobName == ['real']

        when:
        def next = rule.buildAndAssertSuccess(seed)

        then:
        rule.assertLogNotContains('Would delete item real', next)
        !rule.jenkins.getItem('later-preview')
        next.getAction(GeneratedJobsBuildAction).modifiedObjects*.jobName == ['real']
    }
}
