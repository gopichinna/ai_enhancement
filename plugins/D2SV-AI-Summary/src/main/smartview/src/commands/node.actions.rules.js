define([], function () {
  'use strict';

  return [
    {
      command_key: 'D2-SubMenu',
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
