package javaposse.jobdsl.plugin

import com.cloudbees.hudson.plugins.folder.Folder
import hudson.model.FreeStyleBuild
import hudson.model.FreeStyleProject
import hudson.model.Run
import hudson.model.View
import javaposse.jobdsl.plugin.actions.GeneratedJobsBuildAction
import org.junit.Rule
import org.jvnet.hudson.test.JenkinsRule
import spock.lang.Specification
import spock.lang.Unroll

import static javaposse.jobdsl.plugin.LookupStrategy.JENKINS_ROOT
import static javaposse.jobdsl.plugin.LookupStrategy.SEED_JOB

@Unroll
class MixedLookupStrategySpec extends Specification {
    private static final String NOTHING = '// no items'

    @Rule
    public JenkinsRule rule = new JenkinsRule()

    private Folder team
    private FreeStyleProject seed

    def setup() {
        team = rule.jenkins.createProject(Folder, 'team')
        seed = team.createProject(FreeStyleProject, 'seed')
    }

    def 'items removed from a step are deleted when another step generates the same path in another folder'() {
        given:
        def first = step(SEED_JOB, "job('app')\nlistView('apps')")
        def second = lastStep(JENKINS_ROOT, "job('/keep')\njob('/app')\nlistView('/apps')")
        run(first, second)
        def teamJob = team.getItem('app')
        def teamView = team.getView('apps')

        when:
        second.scriptText = "job('/keep')"
        run(first, second)

        then:
        !rule.jenkins.getItem('app')
        !rule.jenkins.getView('apps')
        rule.jenkins.getItem('keep')
        team.getItem('app').is(teamJob)
        team.getView('apps').is(teamView)
        generatedJobMap.keySet() == ['keep', 'team/app'] as Set
    }

    def 'a dry run reports items removed from a step when another step generates the same path in another folder'() {
        given:
        def first = step(SEED_JOB, "job('app')\nlistView('apps')")
        def second = lastStep(JENKINS_ROOT, "job('/keep')\njob('/app')\nlistView('/apps')")
        run(first, second)

        when:
        second.scriptText = "job('/keep')"
        second.dryRun = true
        def preview = run(first, second)

        then:
        rule.assertLogContains('Would delete item /app', preview)
        rule.assertLogContains('Would delete view /apps', preview)
        preview.log.count('Would delete') == 2
        rule.jenkins.getItem('app')
        rule.jenkins.getView('apps')
    }

    def 'items survive when they move to a step with another lookup strategy and dryRun is #dryRun'() {
        given:
        def first = step(SEED_JOB, "job('other')")
        def second = lastStep(JENKINS_ROOT, "job('/keep')\njob('/team/app')\nlistView('/team/apps')")
        run(first, second)
        def app = team.getItem('app')
        def apps = team.getView('apps')
        rule.buildAndAssertSuccess(app)

        when:
        first.scriptText = "job('other')\njob('app')\nlistView('apps')"
        second.scriptText = "job('/keep')"
        second.dryRun = dryRun
        def build = run(first, second)

        then:
        rule.assertLogNotContains('Would delete', build)
        team.getItem('app').is(app)
        app.lastBuild.number == 1
        team.getView('apps').is(apps)
        generatedJobMap['team/app']

        where:
        dryRun << [false, true]
    }

    def 'the same relative path in two steps with #strategies means two items'() {
        given:
        def script = "job('app')\nlistView('apps')"
        run(step(strategies[0], script), lastStep(strategies[1], script))

        when:
        run(
                step(strategies[0], removeFirst ? NOTHING : script),
                lastStep(strategies[1], removeFirst ? script : NOTHING)
        )

        then:
        (team.getItem('app') != null) == teamSurvives
        (team.getView('apps') != null) == teamSurvives
        (rule.jenkins.getItem('app') != null) != teamSurvives
        (rule.jenkins.getView('apps') != null) != teamSurvives

        where:
        strategies               | removeFirst || teamSurvives
        [SEED_JOB, JENKINS_ROOT] | true        || false
        [SEED_JOB, JENKINS_ROOT] | false       || true
        [JENKINS_ROOT, SEED_JOB] | true        || true
        [JENKINS_ROOT, SEED_JOB] | false       || false
    }

    def 'items of builds from older versions are only deleted when no step generates them'() {
        given:
        rule.createFreeStyleProject('other')
        FreeStyleProject unrelated = team.createProject(FreeStyleProject, 'other')
        FreeStyleProject unrelatedRoot = rule.createFreeStyleProject('app')
        def first = step(SEED_JOB, "job('app')")
        def second = lastStep(JENKINS_ROOT, "job('other')")
        // older versions stored the paths of all steps with the lookup strategy of the first step
        def build = run()
        build.addAction(Run.XSTREAM2.fromXML('''<javaposse.jobdsl.plugin.actions.GeneratedJobsBuildAction>
            <modifiedObjects class="linked-hash-set">
                <javaposse.jobdsl.dsl.GeneratedJob><jobName>app</jobName></javaposse.jobdsl.dsl.GeneratedJob>
                <javaposse.jobdsl.dsl.GeneratedJob><jobName>other</jobName></javaposse.jobdsl.dsl.GeneratedJob>
            </modifiedObjects>
            <lookupStrategy>SEED_JOB</lookupStrategy>
        </javaposse.jobdsl.plugin.actions.GeneratedJobsBuildAction>''') as GeneratedJobsBuildAction)

        when:
        second.scriptText = script
        run(first, second)

        then:
        team.getItem('app')
        team.getItem('other').is(unrelated)
        rule.jenkins.getItem('app').is(unrelatedRoot)
        (rule.jenkins.getItem('other') != null) == survives

        where:
        script         || survives
        "job('other')" || true
        NOTHING        || false
    }

    def 'items are deleted when a step changes its lookup strategy and generates other items'() {
        given:
        def script = "job('app')\nlistView('apps')"
        run(lastStep(JENKINS_ROOT, script))

        when:
        run(lastStep(SEED_JOB, script))

        then:
        !rule.jenkins.getItem('app')
        !rule.jenkins.getView('apps')
        team.getItem('app')
        team.getView('apps')
    }

    def 'folders which only have the same name in lower case are different folders'() {
        given:
        Folder one = rule.jenkins.createProject(Folder, '\u0130')
        Folder two = rule.jenkins.createProject(Folder, 'i\u0307')
        def step = lastStep(JENKINS_ROOT, "job('/${one.name}/app')\nlistView('/${one.name}/apps')")
        run(step)

        when:
        step.scriptText = "job('/${two.name}/app')\nlistView('/${two.name}/apps')"
        step.dryRun = true
        def preview = run(step)

        then:
        preview.log.count('Would delete item') == 1
        preview.log.count('Would delete view') == 1

        when:
        step.dryRun = false
        run(step)

        then:
        !one.getView('apps')
        two.getView('apps') instanceof View
        !one.getItem('app')
        two.getItem('app')
    }

    private Map<String, SeedReference> getGeneratedJobMap() {
        rule.jenkins.getDescriptorByType(DescriptorImpl).generatedJobMap
    }

    private static ExecuteDslScripts step(LookupStrategy lookupStrategy, String script) {
        new ExecuteDslScripts(scriptText: script, lookupStrategy: lookupStrategy)
    }

    private static ExecuteDslScripts lastStep(LookupStrategy lookupStrategy, String script) {
        new ExecuteDslScripts(
                scriptText: script,
                lookupStrategy: lookupStrategy,
                removedJobAction: RemovedJobAction.DELETE,
                removedViewAction: RemovedViewAction.DELETE
        )
    }

    private FreeStyleBuild run(ExecuteDslScripts... steps) {
        seed.buildersList.clear()
        seed.buildersList.addAll(steps)
        rule.buildAndAssertSuccess(seed)
    }
}
