package javaposse.jobdsl.dsl.helpers.publisher

import groovy.transform.Canonical
import javaposse.jobdsl.dsl.Context
import javaposse.jobdsl.dsl.ContextHelper
import javaposse.jobdsl.dsl.DslContext
import javaposse.jobdsl.dsl.Preconditions
import javaposse.jobdsl.dsl.helpers.publisher.PostBuildTaskEntryContext.LogText

class PostBuildTaskContext implements Context {
    List<PostBuildTask> tasks = []

    /**
     * Adds a script that will be executed if the output in the console log matches the regular expression. Can be
     * called multiple times to add more scripts.
     */
    void task(String logText, String script, boolean escalate = false, boolean runIfSuccessful = false) {
        Preconditions.checkNotNullOrEmpty(logText, 'Log Text to match is required!')
        Preconditions.checkNotNullOrEmpty(script, 'Script to run is required!')

        tasks << new PostBuildTask(
            logText: logText,
            script: script,
            operator: 'AND',
            escalateStatus: escalate,
            runIfJobSuccessful: runIfSuccessful
        )
    }

    /**
     * Adds a script with one or more console log conditions.
     *
     * @since unreleased
     */
    void task(@DslContext(PostBuildTaskEntryContext) Closure closure) {
        PostBuildTaskEntryContext context = new PostBuildTaskEntryContext()
        ContextHelper.executeInContext(closure, context)
        Preconditions.checkState(!context.logTexts.empty, 'At least one log text is required!')
        Preconditions.checkNotNullOrEmpty(context.script, 'Script to run is required!')

        tasks << new PostBuildTask(
            logTexts: context.logTexts,
            script: context.script,
            escalateStatus: context.escalateStatus,
            runIfJobSuccessful: context.runIfJobSuccessful
        )
    }

    @Canonical
    static class PostBuildTask {
        String logText
        String operator
        String script
        boolean escalateStatus
        boolean runIfJobSuccessful
        List<LogText> logTexts

        List<LogText> getLogTexts() {
            // The original task signature stores a single pattern and operator directly on the task.
            logTexts ?: [new LogText(logText, operator)]
        }
    }
}
