define([
  'nuc/lib/jquery',
  'd2/sdk/commands/command',
  'smart/controls/dialog/dialog.view',
  'd2svaisummary/utils/ai.helpers',
  'd2svaisummary/dialogs/ai.summary.dialog.view'
], function ($, CommandModel, DialogView, AiHelpers, AiSummaryDialogView) {
  'use strict';

  console.log('[D2SV-AI-Summary] >>> ai.summary.command module loaded successfully! <<<');

  var AiSummaryCommand = CommandModel.extend({
    defaults: {
      signature: 'AiSummary',
      command_key: 'AiSummary',
      scope: 'single'
    },

    // 1. Enable ONLY when 1 document is selected (strictly exclude folders & cabinets)
    enabled: function (status) {
      return AiHelpers.isSingleDocumentSelected(status);
    },

    // 2. Called when the backend Java action completes
    execute: function (status) {
      console.log('[D2SV-AI-Summary] >>> execute() called! <<< status:', status);
      var deferred = $.Deferred();

      var node = AiHelpers.extractSingleNode(status);
      var objectName = node && node.get ? node.get('name') : 'Document';
      console.log('[D2SV-AI-Summary] Target document name:', objectName);

      var displayText = AiHelpers.extractDisplayText(status && status.data);
      var dialogTitle = (status && status.data && status.data.title) ? status.data.title : 'AI Summary';
      console.log('[D2SV-AI-Summary] Display summary text:', displayText);

      var bodyView = new AiSummaryDialogView({
        objectName: objectName,
        summaryText: displayText
      });

      var dialog = new DialogView({
        title: dialogTitle,
        largeSize: true,
        view: bodyView,
        buttons: [
          {
            id: 'copyBtn',
            label: 'Copy Response',
            variant: 'primary',
            click: function (_args) {
              AiHelpers.copyTextToClipboard(displayText, dialog.el);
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

  // Support both instance and static invocation from D2 CallService
  AiSummaryCommand.execute = function (status) {
    console.log('[D2SV-AI-Summary] Static AiSummaryCommand.execute invoked! Calling instance.execute...');
    var instance = new AiSummaryCommand();
    return instance.execute(status);
  };

  return AiSummaryCommand;
});
