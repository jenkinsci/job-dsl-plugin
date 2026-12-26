package javaposse.jobdsl.plugin.fixtures;

import org.jenkinsci.Symbol;
import org.kohsuke.stapler.DataBoundConstructor;

@Symbol({"validAlias", "invalid-alias"})
public class AliasedBean {
    @DataBoundConstructor
    public AliasedBean() {}
}
