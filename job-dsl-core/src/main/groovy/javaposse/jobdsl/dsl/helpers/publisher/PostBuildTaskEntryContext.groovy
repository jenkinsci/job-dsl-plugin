package javaposse.jobdsl.dsl.helpers.publisher

import groovy.transform.Canonical
import javaposse.jobdsl.dsl.Context
import javaposse.jobdsl.dsl.Preconditions

/**
 * Configures one script and its console log conditions.
 *
 * @since unreleased
 */
class PostBuildTaskEntryContext implements Context {
    final List<LogText> logTexts = []
    String script
    boolean escalateStatus
    boolean runIfJobSuccessful

    /**
     * Adds a regular expression. The operator joins this condition to the next one and must be AND or OR.
     * Defaults to AND. The last condition's operator is ignored.
     *
     * @since unreleased
     */
    void logText(String pattern, String operator = 'AND') {
        Preconditions.checkNotNullOrEmpty(pattern, 'Log Text to match is required!')
        Preconditions.checkArgument(operator in ['AND', 'OR'], 'Operator must be AND or OR')
        logTexts << new LogText(pattern, operator)
    }

    /**
     * Sets the script to run when the log conditions match.
     *
     * @since unreleased
     */
    void script(String script) {
        this.script = script
    }

    /**
     * Marks the build as failed if the script fails.
     *
     * @since unreleased
     */
    void escalateStatus(boolean escalateStatus = true) {
        this.escalateStatus = escalateStatus
    }

    /**
     * Skips the script if the build result is worse than unstable.
     *
     * @since unreleased
     */
    void runIfJobSuccessful(boolean runIfJobSuccessful = true) {
        this.runIfJobSuccessful = runIfJobSuccessful
    }

    @Canonical
    static class LogText {
        String logText
        String operator
    }
}
