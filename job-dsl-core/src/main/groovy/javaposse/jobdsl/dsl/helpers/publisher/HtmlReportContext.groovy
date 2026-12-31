package javaposse.jobdsl.dsl.helpers.publisher

import javaposse.jobdsl.dsl.AbstractContext
import javaposse.jobdsl.dsl.ContextHelper
import javaposse.jobdsl.dsl.DslContext
import javaposse.jobdsl.dsl.JobManagement
import javaposse.jobdsl.dsl.Preconditions

class HtmlReportContext extends AbstractContext {
    final List<HtmlReportTargetContext> targets = []

    HtmlReportContext(JobManagement jobManagement) {
        super(jobManagement)
    }

    /**
     * Adds a report to publish. Call once per report.
     * Specify a non-empty directory path relative to the workspace. Use a dedicated directory for the report
     * and its assets. Using {@code '.'} for the workspace root can archive unrelated files.
     */
    void report(String reportDir, @DslContext(HtmlReportTargetContext) Closure closure = null) {
        Preconditions.checkNotNullOrEmpty(reportDir, 'Report directory for html publisher is required')

        HtmlReportTargetContext context = new HtmlReportTargetContext(jobManagement, reportDir)
        ContextHelper.executeInContext(closure, context)

        targets << context
    }
}
