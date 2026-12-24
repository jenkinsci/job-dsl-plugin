import { View } from 'backbone.marionette';

import PluginDetail from '../../hbs/pluginDetail.hbs';

export default View.extend({
    template: PluginDetail,

    initialize: function(options) {
        this.listenTo(options.settings, 'change', this.render);
    },

    serializeData: function() {
        return {
            plugin: this.options.plugin,
            usages: this.options.usages.filter(usage => this.options.settings.isVisible(usage.method))
        };
    }
});
