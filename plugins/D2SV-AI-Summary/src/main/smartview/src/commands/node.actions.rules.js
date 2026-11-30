define([], function () {
  'use strict';

  return [
    {
      // Use a unique command_key not in d2/commands/node.actions.rules ckBlacklist
      command_key: 'AiMenu',
      decides: function (item) {
        return item && item.properties && item.properties.subMenuType === 'MenuAI';
      }
    },
    {
      command_key: 'AiCustomPrompt',
      equals: {
        action: 'D2SV_AI_CUSTOM_PROMPT'
      }
    }
  ];
});
