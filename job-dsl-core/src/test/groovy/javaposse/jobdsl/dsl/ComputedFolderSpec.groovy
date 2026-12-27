package javaposse.jobdsl.dsl

import javaposse.jobdsl.dsl.jobs.MultibranchWorkflowJob
import javaposse.jobdsl.dsl.jobs.OrganizationFolderJob
import spock.lang.Specification
import spock.lang.Unroll

class ComputedFolderSpec extends Specification {
    private final JobManagement jobManagement = Mock(JobManagement)

    @Unroll
    def 'disabled defaults to true when called on #type.simpleName'() {
        given:
        ComputedFolder folder = type.newInstance(jobManagement, 'staging')

        expect:
        folder.node.disabled.size() == 0

        when:
        folder.disabled()

        then:
        1 * jobManagement.requireMinimumPluginVersion('cloudbees-folder', '6.1.0', true)
        folder.node.disabled.size() == 1
        folder.node.disabled[0].value() == true

        when:
        folder.disabled(false)

        then:
        1 * jobManagement.requireMinimumPluginVersion('cloudbees-folder', '6.1.0', true)
        folder.node.disabled.size() == 1
        folder.node.disabled[0].value() == false

        where:
        type << [MultibranchWorkflowJob, OrganizationFolderJob]
    }

    def 'reject disabled when the installed Folders plugin is too old'() {
        given:
        ComputedFolder folder = new MultibranchWorkflowJob(jobManagement, 'staging')

        when:
        folder.disabled(true)

        then:
        1 * jobManagement.requireMinimumPluginVersion('cloudbees-folder', '6.1.0', true) >> {
            throw new DslScriptException('Folders plugin is too old')
        }
        thrown(DslScriptException)
        folder.node.disabled.size() == 0
    }
}
