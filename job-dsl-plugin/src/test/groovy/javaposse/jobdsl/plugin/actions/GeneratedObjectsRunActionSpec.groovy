package javaposse.jobdsl.plugin.actions

import com.thoughtworks.xstream.io.WriterWrapper
import hudson.model.Run
import hudson.util.XStream2
import javaposse.jobdsl.dsl.GeneratedJob
import javaposse.jobdsl.plugin.LookupStrategy
import spock.lang.Specification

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
}
