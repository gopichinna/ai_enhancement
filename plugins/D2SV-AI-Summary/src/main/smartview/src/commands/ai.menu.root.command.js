define([
  'nuc/lib/jquery',
  'd2/sdk/commands/command',
  'd2svaisummary/utils/ai.helpers'
], function ($, CommandModel, AiHelpers) {
  'use strict';

  return CommandModel.extend({
    defaults: {
      signature: 'AiMenuRoot',
      command_key: 'AiMenuRoot',
      scope: 'single'
    },

    enabled: function (status) {
      return AiHelpers.isSingleDocumentSelected(status);
    },

    execute: function (_status) {
      return $.Deferred().resolve().promise();
    }
  });
});
