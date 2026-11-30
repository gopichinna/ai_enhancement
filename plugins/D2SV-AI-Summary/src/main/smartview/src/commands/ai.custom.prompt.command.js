define([
  'nuc/lib/jquery',
  'd2/sdk/commands/command',
  'd2/controls/globalmessage/globalmessage',
  'smart/controls/dialog/dialog.view',
  'd2svaisummary/utils/ai.helpers',
  'd2svaisummary/dialogs/ai.custom.prompt.dialog.view'
], function ($, CommandModel, GlobalMessage, DialogView, AiHelpers, AiCustomPromptDialogView) {
  'use strict';

  var AiCustomPromptCommand = CommandModel.extend({
    defaults: {
      signature: 'AiCustomPrompt',
      command_key: 'AiCustomPrompt',
      scope: 'single'
    },

    enabled: function (status) {
      return AiHelpers.isSingleDocumentSelected(status);
    },

    execute: function (status) {
      var deferred = $.Deferred();
      var node = AiHelpers.extractSingleNode(status);
      var objectName = node && node.get ? node.get('name') : 'Document';

      var bodyView = new AiCustomPromptDialogView({
        objectName: objectName,
        node: node,
        context: status && status.context
      });

      var dialog = new DialogView({
        title: 'AI Custom Query',
        largeSize: true,
        view: bodyView,
        buttons: [
          {
            id: 'copyResponseBtn',
            label: 'Copy Response',
            variant: 'primary',
            click: function (_args) {
              var text = bodyView.getLatestResponseText();
              if (!text) {
                GlobalMessage.showMessage('warning', 'Run a prompt first to copy the response.');
                return;
              }
              AiHelpers.copyTextToClipboard(text, dialog.el);
            }
          },
          {
            id: 'closeBtn',
            label: 'Close',
            close: true
          }
        ]
      });

      dialog.show();
      deferred.resolve();
      return deferred.promise();
    }
  });

  return AiCustomPromptCommand;
});
