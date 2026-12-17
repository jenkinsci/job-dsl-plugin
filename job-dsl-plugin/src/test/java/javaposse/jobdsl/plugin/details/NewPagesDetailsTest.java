package javaposse.jobdsl.plugin.details;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.not;

import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import java.util.List;
import javaposse.jobdsl.plugin.ExecuteDslScripts;
import org.htmlunit.html.DomNode;
import org.htmlunit.html.HtmlPage;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

/**
 * What a seed job generated, and the seed job of a generated job, show as details on the new job and build pages,
 * and in the main panel of the classic ones.
 */
public class NewPagesDetailsTest {

    private static final String NEW_JOB_PAGE = "new-job-page.flag.defaultValue";
    private static final String NEW_BUILD_PAGE = "new-build-page.flag.defaultValue";

    @Rule
    public JenkinsRule j = new JenkinsRule();

    private FreeStyleProject seed;
    private FreeStyleBuild seedBuild;

    @Before
    public void setUp() throws Exception {
        seed = j.createFreeStyleProject("seed");
        ExecuteDslScripts dsl = new ExecuteDslScripts();
        dsl.setScriptText("job('generated')\nlistView('generated-view')");
        dsl.setUseScriptText(true);
        seed.getBuildersList().add(dsl);
        seedBuild = j.buildAndAssertSuccess(seed);
    }

    @After
    public void tearDown() {
        System.clearProperty(NEW_JOB_PAGE);
        System.clearProperty(NEW_BUILD_PAGE);
    }

    @Test
    public void newPagesShowDetails() throws Exception {
        System.setProperty(NEW_JOB_PAGE, "true");
        System.setProperty(NEW_BUILD_PAGE, "true");

        HtmlPage seedPage = page(seed.getUrl());
        assertThat(legacyCards(seedPage), empty());
        assertThat(detailsText(seedPage), containsString("1 generated item"));
        assertThat(detailsText(seedPage), containsString("1 generated view"));

        HtmlPage buildPage = page(seedBuild.getUrl());
        assertThat(legacyCards(buildPage), empty());
        assertThat(detailsText(buildPage), containsString("1 generated item"));
        assertThat(detailsText(buildPage), containsString("1 generated view"));

        HtmlPage generatedPage = page("job/generated/");
        assertThat(legacyCards(generatedPage), empty());
        assertThat(detailsText(generatedPage), containsString("Seed job: seed"));
    }

    @Test
    public void classicPagesAreUnchanged() throws Exception {
        String seedPage = page(seed.getUrl()).getWebResponse().getContentAsString();
        assertThat(seedPage, containsString("Generated Items:"));
        assertThat(seedPage, containsString("Generated Views:"));
        assertThat(seedPage, not(containsString("1 generated item")));

        String buildPage = page(seedBuild.getUrl()).getWebResponse().getContentAsString();
        assertThat(buildPage, containsString("Generated Items:"));

        String generatedPage = page("job/generated/").getWebResponse().getContentAsString();
        assertThat(generatedPage, containsString("Seed job:"));
    }

    private HtmlPage page(String url) throws Exception {
        // JenkinsRule closes the web client after the test
        return j.createWebClient().withJavaScriptEnabled(false).goTo(url);
    }

    private static String detailsText(HtmlPage page) {
        return page.querySelectorAll(".jenkins-details").stream()
                .map(DomNode::getTextContent)
                .reduce("", String::concat)
                .replaceAll("\\s+", " ");
    }

    private static List<DomNode> legacyCards(HtmlPage page) {
        return page.querySelectorAll(".jenkins-card").stream()
                .filter(card -> card.querySelector(".jenkins-card__title")
                        .getTextContent()
                        .strip()
                        .equals("Legacy"))
                .toList();
    }
}
