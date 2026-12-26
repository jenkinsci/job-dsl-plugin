package javaposse.jobdsl.dsl.jobs

import javaposse.jobdsl.dsl.DslScriptException
import javaposse.jobdsl.dsl.DslScriptLoader
import javaposse.jobdsl.dsl.JobConfigurationNotFoundException
import javaposse.jobdsl.dsl.JobManagement
import javaposse.jobdsl.dsl.JobTemplateMissingException
import javaposse.jobdsl.dsl.JobTypeMismatchException
import javaposse.jobdsl.dsl.MemoryJobManagement
import spock.lang.Specification

class ProjectTemplateSpec extends Specification {
    private final JobManagement jobManagement = Mock(JobManagement)
    private final FreeStyleJob freestyle = new FreeStyleJob(jobManagement, 'single')
    private final MatrixJob matrix = new MatrixJob(jobManagement, 'multiple')

    def 'a freestyle template supplies the build and the matrix job supplies the axes'() {
        given:
        freestyle.steps {
            shell('make test')
        }
        freestyle.disabled()
        matrix.usingFreeStyleTemplate('single')
        matrix.axes {
            text('OS', 'linux', 'mac')
        }

        when:
        Node result = matrix.node

        then:
        1 * jobManagement.getConfig('single') >> freestyle.xml
        matrix.templateName == 'single'
        result.name() == 'matrix-project'
        result.disabled.text() == 'true'
        result.builders.'hudson.tasks.Shell'.command.text() == 'make test'
        result.axes.size() == 1
        result.axes.'hudson.matrix.TextAxis'.name.text() == 'OS'
        result.executionStrategy.size() == 1
        result.executionStrategy[0].@class == 'hudson.matrix.DefaultMatrixExecutionStrategyImpl'
        result.executionStrategy.runSequentially.text() == 'false'
    }

    def 'a matrix template supplies shared settings without copying the matrix configuration'() {
        given:
        matrix.axes {
            text('OS', 'linux', 'mac')
        }
        matrix.runSequentially()
        matrix.childCustomWorkspace('child')
        matrix.combinationFilter('OS == "linux"')
        matrix.configure { project ->
            project.attributes()['plugin'] = 'matrix-project@1.0'
            project / 'properties' << 'example.Property'(plugin: 'example@1.0') {
                axes('nested')
            }
        }
        matrix.steps {
            shell('make test')
        }
        freestyle.usingMatrixTemplate('multiple')
        freestyle.description('Single build')

        when:
        Node result = freestyle.node

        then:
        1 * jobManagement.getConfig('multiple') >> matrix.xml
        freestyle.templateName == 'multiple'
        result.name() == 'project'
        !result.attributes().containsKey('plugin')
        result.axes.isEmpty()
        result.executionStrategy.isEmpty()
        result.childCustomWorkspace.isEmpty()
        result.combinationFilter.isEmpty()
        result.properties.'example.Property'[0].@plugin == 'example@1.0'
        result.properties.'example.Property'.axes.text() == 'nested'
        result.builders.'hudson.tasks.Shell'.command.text() == 'make test'
        result.description.text() == 'Single build'
    }

    def 'using still rejects a different job type'() {
        given:
        def target = useMatrix ? matrix : freestyle

        when:
        target.using('template')
        target.xml

        then:
        1 * jobManagement.getConfig('template') >> source
        thrown(JobTypeMismatchException)

        where:
        useMatrix | source
        true      | '<project/>'
        false     | '<matrix-project/>'
    }

    def 'the requested template type must match the source'() {
        when:
        matrix.usingFreeStyleTemplate('template')
        matrix.xml

        then:
        1 * jobManagement.getConfig('template') >> source
        JobTypeMismatchException e = thrown()
        e.message.contains('freestyle')

        where:
        source << ['<matrix-project/>', '<flow-definition/>']
    }

    def 'a freestyle job cannot use another freestyle job as a matrix template'() {
        when:
        freestyle.usingMatrixTemplate('template')
        freestyle.xml

        then:
        1 * jobManagement.getConfig('template') >> '<project/>'
        JobTypeMismatchException e = thrown()
        e.message.contains('matrix')
    }

    def 'an empty template name cannot enable conversion'() {
        when:
        matrix.usingFreeStyleTemplate(template)

        then:
        thrown(DslScriptException)
        matrix.templateName == null

        where:
        template << [null, '']
    }

    def 'only one template can be specified'() {
        when:
        freestyle.usingMatrixTemplate('matrix')
        freestyle.using('second')

        then:
        thrown(DslScriptException)
        freestyle.templateName == 'matrix'
    }

    def 'a missing template still reports its name'() {
        when:
        matrix.usingFreeStyleTemplate('missing')
        matrix.xml

        then:
        1 * jobManagement.getConfig('missing') >> { throw new JobConfigurationNotFoundException('missing') }
        JobTemplateMissingException e = thrown()
        e.message.contains('missing')
    }

    def 'the loader tracks both templates and applies job settings on each run'() {
        given:
        def management = new MemoryJobManagement()
        def loader = new DslScriptLoader(management)
        management.availableConfigs['base'] = '<project><description>Initial</description></project>'
        management.availableConfigs['grid'] = '<matrix-project><axes/><description>Grid</description></matrix-project>'
        String script = '''
            matrixJob('multiple') {
                usingFreeStyleTemplate('base')
                runSequentially()
            }
            freeStyleJob('single') {
                usingMatrixTemplate('grid')
            }
        '''

        when:
        def jobs = loader.runScript(script).jobs

        then:
        jobs.collectEntries { [(it.jobName): it.templateName] } == [multiple: 'base', single: 'grid']
        management.savedConfigs['multiple'].contains('<description>Initial</description>')
        management.savedConfigs['single'].contains('<description>Grid</description>')

        when:
        management.availableConfigs['base'] = '<project><description>Updated</description></project>'
        loader.runScript(script)
        Node result = new XmlParser().parseText(management.savedConfigs['multiple'])

        then:
        result.name() == 'matrix-project'
        result.description.text() == 'Updated'
        result.executionStrategy.runSequentially.text() == 'true'
        result.axes.size() == 1
    }
}
