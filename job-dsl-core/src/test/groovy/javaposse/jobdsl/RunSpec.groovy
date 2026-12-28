package javaposse.jobdsl

import spock.lang.Specification

import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

class RunSpec extends Specification {
    def 'reports a missing script with or without the classpath flag'() {
        given:
        Logger logger = Logger.getLogger(Run.name)
        Handler handler = Mock(Handler)
        logger.addHandler(handler)

        when:
        Run.main(args as String[])

        then:
        1 * handler.publish({ LogRecord record ->
            record.level == Level.SEVERE && record.message == 'Script name is required'
        })

        cleanup:
        logger.removeHandler(handler)

        where:
        args << [[], ['-j']]
    }
}
