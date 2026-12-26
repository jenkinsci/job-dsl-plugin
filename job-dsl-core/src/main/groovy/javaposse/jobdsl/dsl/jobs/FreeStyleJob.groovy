package javaposse.jobdsl.dsl.jobs

import javaposse.jobdsl.dsl.JobManagement
import javaposse.jobdsl.dsl.JobTypeMismatchException
import javaposse.jobdsl.dsl.Project

import static javaposse.jobdsl.dsl.Preconditions.checkNotNullOrEmpty

class FreeStyleJob extends Project {
    private boolean matrixTemplate

    FreeStyleJob(JobManagement jobManagement, String name) {
        super(jobManagement, name)
    }

    /**
     * Starts with a matrix job's configuration, omitting the axes, combination filter, execution strategy
     * and child workspace. Use {@code using} for a freestyle template.
     */
    void usingMatrixTemplate(String templateName) {
        checkNotNullOrEmpty(templateName, 'Template name must not be empty')
        using(templateName)
        matrixTemplate = true
    }

    @Override
    protected Node resolveTemplate(Node template, Node defaults) {
        if (!matrixTemplate) {
            return super.resolveTemplate(template, defaults)
        }
        if (template.name() != 'matrix-project') {
            throw new JobTypeMismatchException(name, templateName, 'matrix')
        }
        Node result = new Node(null, defaults.name())
        template.children().findAll {
            !(it.name() in ['axes', 'combinationFilter', 'executionStrategy', 'childCustomWorkspace'])
        }.each { result.append(it) }
        result
    }
}
