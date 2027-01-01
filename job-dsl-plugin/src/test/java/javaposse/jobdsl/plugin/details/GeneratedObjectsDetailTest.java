package javaposse.jobdsl.plugin.details;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;

import hudson.model.Actionable;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import jenkins.model.details.RelatedItem;
import org.junit.Test;

/**
 * The page shows a seed job's generated objects as a count, so it must not make an entry for each of them.
 */
public class GeneratedObjectsDetailTest {

    private final AtomicInteger lookups = new AtomicInteger();
    private final AtomicInteger entriesMade = new AtomicInteger();

    private final GeneratedObjectsDetail<String> detail = new GeneratedObjectsDetail<>(
            new Seed(),
            () -> {
                lookups.incrementAndGet();
                return List.of("a", "b", "c");
            },
            name -> {
                entriesMade.incrementAndGet();
                return new RelatedItem(name, "job/" + name + "/", null);
            },
            count -> count + " generated items");

    @Test
    public void countsWithoutMakingEntries() {
        assertThat(detail.isEmpty(), is(false));
        assertThat(detail.getDisplayName(), is("3 generated items"));
        assertThat(entriesMade.get(), is(0));
        assertThat(lookups.get(), is(1));
    }

    @Test
    public void makesTheEntriesForTheDialog() {
        assertThat(detail.getDisplayName(), is("3 generated items"));
        assertThat(detail.getItems().stream().map(RelatedItem::getDisplayName).toList(), contains("a", "b", "c"));
        assertThat(entriesMade.get(), is(3));
        assertThat(lookups.get(), is(1));
    }

    private static final class Seed extends Actionable {
        @Override
        public String getDisplayName() {
            return "seed";
        }

        @Override
        public String getSearchUrl() {
            return "job/seed/";
        }
    }
}
