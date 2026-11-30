define([
  'nuc/lib/jquery',
  'nuc/lib/marionette',
  'nuc/utils/url',
  'csui/utils/contexts/factories/connector',
  'dctmw/utils/rest.resources',
  'd2/utils/constants',
  'd2/controls/globalmessage/globalmessage',
  'd2svaisummary/utils/ai.helpers',
  'hbs!d2svaisummary/dialogs/impl/ai.custom.prompt.dialog'
], function ($, Marionette, Url, ConnectorFactory, RestResources, Constants, GlobalMessage, AiHelpers, template) {
  'use strict';

  return Marionette.ItemView.extend({
    template: template,

    ui: {
      promptInput: '.ai-custom-prompt-input',
      runBtn: '.ai-run-prompt-btn',
      statusText: '.ai-prompt-status',
      responseSection: '.ai-response-section',
      responseArea: '.ai-response-text-area'
    },

    events: {
      'click @ui.runBtn': 'onRunPrompt'
    },

    initialize: function () {
      this.latestResponseText = '';
    },

    templateHelpers: function () {
      return {
        objectName: this.options.objectName || 'Document',
        initialPrompt: this.options.initialPrompt || ''
      };
    },

    getLatestResponseText: function () {
      return this.latestResponseText;
    },

    onRunPrompt: function (e) {
      if (e) {
        e.preventDefault();
      }
      var promptVal = (this.ui.promptInput.val() || '').trim();
      if (!promptVal) {
        GlobalMessage.showMessage('warning', 'Please enter a prompt before running.');
        this.ui.promptInput.focus();
        return;
      }

      var node = this.options.node;
      var context = this.options.context;
      if (!node || !context) {
        GlobalMessage.showMessage('error', 'Missing document or SmartView context.');
        return;
      }

      var connector = context.getObject(ConnectorFactory);
      var repoName = RestResources.getCurrentRepository().get('name');
      var url = connector.connection.url + '/repositories/' + repoName + '/d2-generic-action-service';
      var parameters = {
        service_name: 'com.opentext.d2.smartview.d2svaisummary.actions.AiSummaryAction',
        method_name: 'execute',
        object_ids: [node.get('id')]
      };
      url = Url.appendQuery(url, Url.combineQueryString(parameters));

      var self = this;
      this.ui.runBtn.prop('disabled', true).text('Running...');
      this.ui.statusText.text('Extracting document and querying AI...');

      $.ajax(connector.extendAjaxOptions({
        url: url,
        type: 'POST',
        data: JSON.stringify({
          properties: {
            customPrompt: promptVal
          }
        }),
        headers: {
          'Content-Type': Constants.MediaTypes.DCTM_JSON
        },
        success: function (response) {
          var props = response && response.properties ? response.properties : response;
          var displayText = AiHelpers.extractDisplayText(props);
          self.latestResponseText = displayText;
          self.ui.responseArea.text(displayText);
          self.ui.responseSection.show();
          self.ui.statusText.text('Completed.');
        },
        error: function (err) {
          var msg = (err && err.responseJSON && err.responseJSON.message) || (err && err.statusText) || 'Request failed';
          self.ui.statusText.text('Error: ' + msg);
          GlobalMessage.showMessage('error', msg);
        },
        complete: function () {
          self.ui.runBtn.prop('disabled', false).text('Run Prompt');
        }
      }));
    }
  });
});
