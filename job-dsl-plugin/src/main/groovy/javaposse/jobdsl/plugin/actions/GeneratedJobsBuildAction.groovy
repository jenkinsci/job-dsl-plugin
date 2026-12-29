package javaposse.jobdsl.plugin.actions

import hudson.model.Action
import hudson.model.Item
import javaposse.jobdsl.dsl.GeneratedJob
import javaposse.jobdsl.plugin.LookupStrategy

import static javaposse.jobdsl.plugin.LookupStrategy.JENKINS_ROOT

class GeneratedJobsBuildAction extends GeneratedPathsRunAction<GeneratedJob> {
    @SuppressWarnings('UnnecessaryTransientModifier')
    @Deprecated
    private transient Set<GeneratedJob> modifiedJobs

    GeneratedJobsBuildAction(Collection<GeneratedJob> modifiedJobs, LookupStrategy lookupStrategy) {
        super(modifiedJobs, lookupStrategy)
    }

    Iterable<Item> getItems() {
        Set<Item> result = []
        for (GeneratedJob job : modifiedObjects) {
            Item item = lookupStrategy.getItem(owner.parent, job.jobName, Item)
            if (item != null) {
                result << item
            }
        }
        result.toSorted(Comparators.ITEM_COMPARATOR)
    }

    @Override
    Collection<? extends Action> getProjectActions() {
        Collections.singleton(new GeneratedJobsAction(owner.parent))
    }

    @Override
    protected String getPath(GeneratedJob object) {
        object.jobName
    }

    @Override
    protected GeneratedJob withPath(GeneratedJob object, String path) {
        new GeneratedJob(object.templateName, path)
    }

    @SuppressWarnings(['UnusedPrivateMethod', 'GroovyUnusedDeclaration'])
    private Object readResolve() {
        if (lookupStrategy == null || modifiedObjects == null) {
            new GeneratedJobsBuildAction(modifiedObjects ?: modifiedJobs, lookupStrategy ?: JENKINS_ROOT)
        } else {
            this
        }
    }
}
