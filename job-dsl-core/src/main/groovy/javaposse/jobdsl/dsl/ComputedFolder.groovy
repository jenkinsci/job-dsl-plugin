package javaposse.jobdsl.dsl

import javaposse.jobdsl.dsl.helpers.triggers.MultibranchWorkflowTriggerContext
import javaposse.jobdsl.dsl.helpers.workflow.OrphanedItemStrategyContext

/**
 * @since 1.58
 */
abstract class ComputedFolder extends AbstractFolder {
    protected ComputedFolder(final JobManagement jobManagement, final String name) {
        super(jobManagement, name)
    }

    /**
     * Disables indexing for a multibranch Pipeline or organization folder.
     * Defaults to {@code true} when called. Pass {@code false} to enable indexing.
     *
     * @since unreleased
     */
    @RequiresPlugin(id = 'cloudbees-folder', minimumVersion = '6.1.0', failIfMissing = true)
    void disabled(boolean shouldDisable = true) {
        configure { Node project ->
            project / methodMissing('disabled', shouldDisable)
        }
    }

    /**
     * Adds build triggers to the job.
     */
    void triggers(@DslContext(MultibranchWorkflowTriggerContext) Closure closure) {
        MultibranchWorkflowTriggerContext context = new MultibranchWorkflowTriggerContext(jobManagement, this)
        ContextHelper.executeInContext(closure, context)

        configure { Node project ->
            context.triggerNodes.each {
                project / 'triggers' << it
            }
        }
    }

    /**
     * Sets the orphaned branch strategy.
     */
    void orphanedItemStrategy(@DslContext(OrphanedItemStrategyContext) Closure closure) {
        OrphanedItemStrategyContext context = new OrphanedItemStrategyContext(jobManagement, this)
        ContextHelper.executeInContext(closure, context)

        if (context.orphanedItemStrategyNode != null) {
            configure { Node project ->
                Node orphanedItemStrategy = project / 'orphanedItemStrategy'
                if (orphanedItemStrategy) {
                    // there can only be only one orphanedItemStrategy, so remove if there
                    project.remove(orphanedItemStrategy)
                }

                project << context.orphanedItemStrategyNode
            }
        }
    }
}
