package javaposse.jobdsl.plugin

import com.cloudbees.hudson.plugins.folder.AbstractFolderProperty
import hudson.model.Items
import javaposse.jobdsl.dsl.Item

class DslItemConfigurer {
    private static final String XML_HEADER = "<?xml version='1.1' encoding='UTF-8'?>"

    /**
     * Merge an {@link AbstractFolderProperty} into a new {@link Item}'s properties.
     *
     * @param item the property to merge
     * @param dslItem the DSL item to merge the properties into
     */
    static void mergeCredentials(AbstractFolderProperty<?> property, Item dslItem) {
        String xml = Items.XSTREAM2.toXML(property)
        Node node = new XmlParser().parseText(XML_HEADER + xml)
        dslItem.configure { p -> p / 'properties' << node }
    }

    /**
     * Get the XML of an {@link Item} with the config files of a folder, unless the item defines config files.
     *
     * The files are inserted as Jenkins writes them. Parsing and printing them like the credentials would convert
     * Windows line ends and empty the files that contain only white space.
     *
     * @param property the property that holds the config files of the folder
     * @param dslItem the DSL item to merge the config files into
     * @return the XML of the item
     */
    static String mergeConfigFiles(AbstractFolderProperty<?> property, Item dslItem) {
        String name = property.class.name
        boolean defined = false
        dslItem.configure { p ->
            Node properties = p / 'properties'
            defined = properties.children().any { it instanceof Node && it.name() == name }
            if (!defined) {
                properties.appendNode(name)
            }
        }

        String xml = dslItem.xml
        defined ? xml : xml.replace("<$name></$name>", Items.XSTREAM2.toXML(property))
    }
}
