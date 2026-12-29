package javaposse.jobdsl.plugin.actions

import com.thoughtworks.xstream.io.WriterWrapper
import hudson.model.Run
import hudson.util.XStream2
import javaposse.jobdsl.dsl.GeneratedJob
import javaposse.jobdsl.plugin.LookupStrategy
import spock.lang.Specification

import static javaposse.jobdsl.plugin.LookupStrategy.JENKINS_ROOT
import static javaposse.jobdsl.plugin.LookupStrategy.SEED_JOB

class GeneratedObjectsRunActionSpec extends Specification {
    def 'a run save sees a stable set when the next DSL step adds jobs'() {
        given:
        GeneratedJob first = new GeneratedJob(null, 'first')
        GeneratedJob second = new GeneratedJob(null, 'second')
        GeneratedJob third = new GeneratedJob(null, 'third')
        GeneratedJobsBuildAction action = new GeneratedJobsBuildAction([first, second], LookupStrategy.JENKINS_ROOT)
        StringWriter xml = new StringWriter()
        WriterWrapper writer = new WriterWrapper(XStream2.defaultDriver.createWriter(xml)) {
            @Override
            void setValue(String value) {
                super.setValue(value)
                if (value == 'first') {
                    // XStream is partway through the set when another step updates the action.
                    action.addModifiedObjects([second, third])
                }
            }
        }

        when:
        Run.XSTREAM2.marshal(action, writer)
        writer.flush()
        GeneratedJobsBuildAction saved = Run.XSTREAM2.fromXML(xml.toString()) as GeneratedJobsBuildAction

        then:
        saved.modifiedObjects.toList() == [first, second]
        action.modifiedObjects.toList() == [first, second, third]

        cleanup:
        writer.close()
    }

    def 'saved paths of steps with #first and #second can be looked up with a single strategy'() {
        given:
        def jobs = [new GeneratedJob('template', 'one'), new GeneratedJob(null, '/two')]
        def action = new GeneratedJobsBuildAction(jobs, first)
        action.addModifiedObjects([new GeneratedJob(null, 'three')], second)

        when:
        def saved = Run.XSTREAM2.fromXML(Run.XSTREAM2.toXML(action)) as GeneratedJobsBuildAction

        then:
        saved.modifiedObjects*.jobName as Set == names as Set
        saved.modifiedObjects*.templateName.findAll() == ['template']
        saved.possibleLookupStrategies == [strategy] as Set
        saved.getLookupStrategy(null) == strategy

        where:
        first        | second       || strategy     | names
        JENKINS_ROOT | JENKINS_ROOT || JENKINS_ROOT | ['one', '/two', 'three']
        JENKINS_ROOT | SEED_JOB     || SEED_JOB     | ['/one', '/two', 'three']
        SEED_JOB     | JENKINS_ROOT || SEED_JOB     | ['one', '/two', '/three']
        SEED_JOB     | SEED_JOB     || SEED_JOB     | ['one', '/two', 'three']
    }
}
