package javaposse.jobdsl.dsl

import javaposse.jobdsl.dsl.helpers.triggers.TriggerContext
import javaposse.jobdsl.dsl.views.ListView
import javaposse.jobdsl.dsl.views.jobfilter.Status
import spock.lang.Specification

// String case conversion uses the JVM default. Surefire runs each spec in its own JVM.
@SuppressWarnings('LocaleSetDefault')
class LocaleIndependentXmlSpec extends Specification {
    private final Locale originalLocale = Locale.default
    private final Locale originalDisplayLocale = Locale.getDefault(Locale.Category.DISPLAY)
    private final Locale originalFormatLocale = Locale.getDefault(Locale.Category.FORMAT)
    private final JobManagement jobManagement = Mock(JobManagement)

    def setup() {
        Locale.default = Locale.forLanguageTag('tr-TR')
    }

    def cleanup() {
        Locale.default = originalLocale
        Locale.setDefault(Locale.Category.DISPLAY, originalDisplayLocale)
        Locale.setDefault(Locale.Category.FORMAT, originalFormatLocale)
    }

    def 'job status filters keep the failed and disabled element names under a Turkish locale'() {
        given:
        ListView view = new ListView(jobManagement, 'test')

        when:
        view.jobFilters {
            status {
                status(Status.DISABLED)
            }
        }

        then:
        Node filter = view.node.jobFilters[0].children()[0]
        filter.disabled*.value() == [true]
        filter.failed*.value() == [false]
    }

    def 'Gerrit strips the plain prefix from project and branch patterns under a Turkish locale'() {
        given:
        TriggerContext context = new TriggerContext(jobManagement, Mock(Item))

        when:
        context.gerrit {
            project('plain:MyProject', 'plain:main')
        }

        then:
        Node project = context.triggerNodes[0].gerritProjects[0].children()[0]
        project.pattern[0].value() == 'MyProject'
        project.branches[0].children()[0].pattern[0].value() == 'main'
    }
}
