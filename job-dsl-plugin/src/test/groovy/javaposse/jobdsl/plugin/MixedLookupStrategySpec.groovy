package javaposse.jobdsl.plugin

import com.cloudbees.hudson.plugins.folder.Folder
import hudson.Util
import hudson.model.FreeStyleBuild
import hudson.model.FreeStyleProject
import hudson.model.ListView
import hudson.model.Run
import hudson.model.View
import javaposse.jobdsl.plugin.actions.GeneratedJobsBuildAction
import javaposse.jobdsl.plugin.actions.GeneratedViewsBuildAction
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

    def 'items of builds from older versions survive when a step still generates them'() {
        given:
        rule.createFreeStyleProject('other')
        FreeStyleProject unrelated = team.createProject(FreeStyleProject, 'other')
        FreeStyleProject unrelatedRoot = rule.createFreeStyleProject('app')
        run().addAction(legacyJobs('app', 'other'))

        when:
        run(step(SEED_JOB, "job('app')"), lastStep(JENKINS_ROOT, "job('other')"))

        then:
        team.getItem('app')
        team.getItem('other').is(unrelated)
        rule.jenkins.getItem('app').is(unrelatedRoot)
        rule.jenkins.getItem('other')
    }

    def 'builds from older versions with ambiguous paths: #action with #lookupStrategy and dryRun #dryRun is safe'() {
        given:
        def apps = [rule.jenkins, team]*.createProject(FreeStyleProject, 'app')
        apps.each { rule.buildAndAssertSuccess(it) }
        def views = [rule.jenkins, team].collect { it.addView(new ListView('apps')); it.getView('apps') }
        rule.createFreeStyleProject('old')
        rule.jenkins.addView(new ListView('old-view'))
        generatedJobMap['app'] = new SeedReference('another-seed')
        generatedJobMap['team/app'] = new SeedReference(seed.fullName)
        def build = run()
        build.addAction(legacyJobs('app', '/old'))
        build.addAction(legacyViews('apps', '/old-view'))

        when:
        def last = lastStep(lookupStrategy, "job('/keep')")
        last.removedJobAction = action
        last.dryRun = dryRun
        build = run(last)

        then:
        [rule.jenkins, team]*.getItem('app') == apps
        apps*.lastBuild*.number == [1, 1]
        apps*.disabled == [false, false]
        [rule.jenkins, team]*.getView('apps') == views
        build.log.count('Would delete') == (dryRun ? 2 : 0)
        generatedJobMap['app'].seedJobName == 'another-seed'
        generatedJobMap.containsKey('team/app') == dryRun

        and: 'absolute paths are not ambiguous'
        (rule.jenkins.getItem('old') == null) == (action == RemovedJobAction.DELETE && !dryRun)
        (rule.jenkins.getView('old-view') == null) == !dryRun

        where:
        lookupStrategy | action                   | dryRun
        JENKINS_ROOT   | RemovedJobAction.DELETE  | false
        JENKINS_ROOT   | RemovedJobAction.DELETE  | true
        JENKINS_ROOT   | RemovedJobAction.DISABLE | false
        SEED_JOB       | RemovedJobAction.DELETE  | false
    }

    def 'items of builds from older versions are deleted when the seed is not in a folder'() {
        given:
        seed = rule.createFreeStyleProject('seed')
        rule.createFreeStyleProject('app')
        rule.jenkins.addView(new ListView('apps'))
        def build = run()
        build.addAction(legacyJobs('app'))
        build.addAction(legacyViews('apps'))

        when:
        run(lastStep(JENKINS_ROOT, "job('/keep')"))

        then:
        !rule.jenkins.getItem('app')
        !rule.jenkins.getView('apps')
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

    def 'a step using #first finds template #name when the next step uses #second'() {
        given:
        def template = team.createProject(FreeStyleProject, 'template')

        when:
        run(step(first, "job('/team/app') { using('$name') }"), step(second, "job('/other')"))

        then:
        generatedJobMap.keySet() == ['team/app', 'other'] as Set
        generatedJobMap['team/app'].templateJobName == 'team/template'
        templateDigests(name) == [digest(template)]

        where:
        first        | second       | name
        SEED_JOB     | JENKINS_ROOT | 'template'
        JENKINS_ROOT | SEED_JOB     | 'team/template'
    }

    def 'the digest of a template is kept when the next step finds another item with the same path'() {
        given:
        def template = team.createProject(FreeStyleProject, 'template')
        def unrelated = rule.jenkins.createProject(FreeStyleProject, 'template')
        unrelated.description = 'unrelated'
        unrelated.save()

        when:
        run(step(SEED_JOB, "job('app') { using('template') }"), step(JENKINS_ROOT, NOTHING))

        then:
        digest(template) != digest(unrelated)
        templateDigests('template') == [digest(template)]
    }

    private static String digest(FreeStyleProject project) {
        Util.getDigestOf(project.configFile.file)
    }

    private List<String> templateDigests(String name) {
        rule.jenkins.getDescriptorByType(DescriptorImpl).templateJobMap.get(name)*.digest
    }

    // Older versions stored the paths of all steps with the lookup strategy of the first step.
    private static GeneratedJobsBuildAction legacyJobs(String... names) {
        legacyAction(GeneratedJobsBuildAction, names.collect {
            "<javaposse.jobdsl.dsl.GeneratedJob><jobName>${it}</jobName></javaposse.jobdsl.dsl.GeneratedJob>"
        })
    }

    private static GeneratedViewsBuildAction legacyViews(String... names) {
        legacyAction(GeneratedViewsBuildAction, names.collect {
            "<javaposse.jobdsl.dsl.GeneratedView><name>${it}</name></javaposse.jobdsl.dsl.GeneratedView>"
        })
    }

    private static <T> T legacyAction(Class<T> type, List<String> objects) {
        Run.XSTREAM2.fromXML("""<${type.name}>
            <modifiedObjects class="linked-hash-set">${objects.join('')}</modifiedObjects>
            <lookupStrategy>SEED_JOB</lookupStrategy>
        </${type.name}>""") as T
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
