csui.define('d2svaisummary/utils/ai.helpers',[
  'nuc/lib/jquery',
  'csui/utils/commandhelper',
  'dctmw/utils/constants',
  'd2/controls/globalmessage/globalmessage'
], function ($, CommandHelper, Constants, GlobalMessage) {
  'use strict';

  function isSingleDocumentSelected(status) {
    var nodes = CommandHelper.getAtLeastOneNode(status);
    if (!nodes || nodes.length !== 1) {
      return false;
    }
    var node = nodes.at ? nodes.at(0) : (nodes.models ? nodes.models[0] : nodes[0]);
    if (!node || typeof node.get !== 'function') {
      return false;
    }
    if (node.get('container') === true || node.get('is_container') === true) {
      return false;
    }
    var nodeType = node.get('type');
    if (nodeType === 0 || nodeType === '0' || nodeType === 142 || nodeType === '142' || nodeType === 141 || nodeType === '141') {
      return false;
    }
    var typeName = (node.get('type_name') || node.get('typeName') || '').toLowerCase();
    if (typeName === 'dm_folder' || typeName === 'dm_cabinet' || typeName.indexOf('folder') !== -1 || typeName.indexOf('cabinet') !== -1) {
      return false;
    }
    return nodeType == 144 || nodeType === Constants.Types.DOCUMENT || node.get('container') === false;
  }

  function extractSingleNode(status) {
    var node = null;
    if (status) {
      var nodes = status.nodes || status.collection;
      if (nodes) {
        node = nodes.at ? nodes.at(0) : (nodes.models ? nodes.models[0] : nodes[0]);
      }
    }
    return node || CommandHelper.getJustOneNode(status);
  }

  function extractDisplayText(rawData) {
    var rawSummary = 'No summary returned.';
    if (rawData) {
      if (typeof rawData === 'string') {
        rawSummary = rawData;
      } else if (rawData.text) {
        rawSummary = rawData.text;
      } else if (rawData.summary) {
        rawSummary = rawData.summary;
      } else if (rawData.result) {
        rawSummary = rawData.result;
      } else if (rawData.RETURNED) {
        rawSummary = rawData.RETURNED;
      } else if (rawData.output) {
        rawSummary = rawData.output;
      } else if (rawData.ai_summary) {
        rawSummary = rawData.ai_summary;
      }
    }

    var displayText = rawSummary;
    try {
      var parsed = JSON.parse(rawSummary);
      if (parsed.text) {
        displayText = parsed.text;
      } else if (parsed.summary) {
        displayText = parsed.summary;
      } else if (parsed.response) {
        displayText = parsed.response;
      }
    } catch (_e) {
      // Plain text
    }
    return displayText;
  }

  /**
   * Copies text reliably inside SmartUI modals even on non-HTTPS origins.
   * Appending the temporary textarea inside containerEl avoids the Bootstrap/SmartUI
   * modal focus-trap that blocks selection when appended to document.body.
   */
  function copyTextToClipboard(text, containerEl) {
    var deferred = $.Deferred();
    var textToCopy = text || '';

    function fallbackCopy() {
      var host = (containerEl && containerEl.appendChild) ? containerEl : document.body;
      var el = document.createElement('textarea');
      el.value = textToCopy;
      el.setAttribute('readonly', '');
      el.style.position = 'fixed';
      el.style.top = '0';
      el.style.left = '0';
      el.style.width = '1px';
      el.style.height = '1px';
      el.style.opacity = '0';
      host.appendChild(el);
      el.focus();
      el.select();
      if (typeof el.setSelectionRange === 'function') {
        el.setSelectionRange(0, textToCopy.length);
      }
      var ok = false;
      try {
        ok = document.execCommand('copy');
      } catch (_err) {
        ok = false;
      }
      host.removeChild(el);
      if (ok) {
        GlobalMessage.showMessage('success', 'Copied to clipboard!');
        deferred.resolve();
      } else {
        GlobalMessage.showMessage('error', 'Could not copy automatically. Please select and copy the text.');
        deferred.reject();
      }
    }

    if (navigator.clipboard && window.isSecureContext) {
      navigator.clipboard.writeText(textToCopy).then(function () {
        GlobalMessage.showMessage('success', 'Copied to clipboard!');
        deferred.resolve();
      }, function () {
        fallbackCopy();
      });
    } else {
      fallbackCopy();
    }

    return deferred.promise();
  }

  return {
    isSingleDocumentSelected: isSingleDocumentSelected,
    extractSingleNode: extractSingleNode,
    extractDisplayText: extractDisplayText,
    copyTextToClipboard: copyTextToClipboard
  };
});


csui.define('d2svaisummary/commands/node.actions.rules',[], function () {
  'use strict';

  return [
    {
      command_key: 'AiMenuRoot',
      equals: {
        action: 'D2SV_AI_MENU_ROOT'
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


csui.define('d2svaisummary/commands/ai.menu.root.command',[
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


/* START_TEMPLATE */
csui.define('hbs!d2svaisummary/dialogs/impl/ai.summary.dialog',['module','hbs','nuc/lib/handlebars'], function( module, hbs, Handlebars ){ 
var t = Handlebars.template({"compiler":[8,">= 4.3.0"],"main":function(container,depth0,helpers,partials,data) {
    var helper, lookupProperty = container.lookupProperty || function(parent, propertyName) {
        if (Object.prototype.hasOwnProperty.call(parent, propertyName)) {
          return parent[propertyName];
        }
        return undefined
    };

  return "<div class=\"ai-summary-modal-container\" style=\"padding: 16px; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif;\">\n  \n  <div style=\"background-color: #f0f7fb; border-left: 4px solid #0072aa; padding: 10px 14px; margin-bottom: 14px; border-radius: 4px;\">\n    <strong>Document:</strong> <span style=\"color: #0072aa; font-weight: 600;\">"
    + container.escapeExpression(((helper = (helper = lookupProperty(helpers,"objectName") || (depth0 != null ? lookupProperty(depth0,"objectName") : depth0)) != null ? helper : container.hooks.helperMissing),(typeof helper === "function" ? helper.call(depth0 != null ? depth0 : (container.nullContext || {}),{"name":"objectName","hash":{},"loc":{"start":{"line":4,"column":79},"end":{"line":4,"column":93}}}) : helper)))
    + "</span>\n  </div>\n\n  <div style=\"font-weight: 600; margin-bottom: 6px; color: #333;\">AI Response:</div>\n\n  <div class=\"summary-text-area\" \n       style=\"max-height: 380px; overflow-y: auto; background-color: #fff; border: 1px solid #ccd1d5; border-radius: 4px; padding: 14px; font-size: 14px; line-height: 1.6; color: #222; white-space: pre-wrap;\">"
    + container.escapeExpression(((helper = (helper = lookupProperty(helpers,"summaryText") || (depth0 != null ? lookupProperty(depth0,"summaryText") : depth0)) != null ? helper : container.hooks.helperMissing),(typeof helper === "function" ? helper.call(depth0 != null ? depth0 : (container.nullContext || {}),{"name":"summaryText","hash":{},"loc":{"start":{"line":10,"column":209},"end":{"line":10,"column":224}}}) : helper)))
    + "</div>\n\n</div>\n";
}});
Handlebars.registerPartial('d2svaisummary_dialogs_impl_ai.summary.dialog', t);
return t;
});
/* END_TEMPLATE */
;

csui.define('d2svaisummary/dialogs/ai.summary.dialog.view',[
  'nuc/lib/marionette',
  'hbs!d2svaisummary/dialogs/impl/ai.summary.dialog'
], function (Marionette, template) {
  'use strict';

  return Marionette.ItemView.extend({
    template: template,

    templateHelpers: function () {
      return {
        objectName: this.options.objectName || 'Document',
        summaryText: this.options.summaryText || 'No summary available.'
      };
    }
  });
});


csui.define('d2svaisummary/commands/ai.summary.command',[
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


/* START_TEMPLATE */
csui.define('hbs!d2svaisummary/dialogs/impl/ai.custom.prompt.dialog',['module','hbs','nuc/lib/handlebars'], function( module, hbs, Handlebars ){ 
var t = Handlebars.template({"compiler":[8,">= 4.3.0"],"main":function(container,depth0,helpers,partials,data) {
    var helper, lookupProperty = container.lookupProperty || function(parent, propertyName) {
        if (Object.prototype.hasOwnProperty.call(parent, propertyName)) {
          return parent[propertyName];
        }
        return undefined
    };

  return "<div class=\"ai-custom-prompt-container\" style=\"padding: 16px; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif;\">\n\n  <div style=\"background-color: #f0f7fb; border-left: 4px solid #0072aa; padding: 10px 14px; margin-bottom: 14px; border-radius: 4px;\">\n    <strong>Document:</strong> <span style=\"color: #0072aa; font-weight: 600;\">"
    + container.escapeExpression(((helper = (helper = lookupProperty(helpers,"objectName") || (depth0 != null ? lookupProperty(depth0,"objectName") : depth0)) != null ? helper : container.hooks.helperMissing),(typeof helper === "function" ? helper.call(depth0 != null ? depth0 : (container.nullContext || {}),{"name":"objectName","hash":{},"loc":{"start":{"line":4,"column":79},"end":{"line":4,"column":93}}}) : helper)))
    + "</span>\n  </div>\n\n  <div style=\"margin-bottom: 12px;\">\n    <label for=\"ai-custom-prompt-input\" style=\"display: block; font-weight: 600; margin-bottom: 6px; color: #333;\">\n      Enter your prompt:\n    </label>\n    <textarea id=\"ai-custom-prompt-input\"\n              class=\"ai-custom-prompt-input\"\n              rows=\"4\"\n              placeholder=\"e.g., Extract all obligations, deadlines, and key risks from this document...\"\n              style=\"width: 100%; box-sizing: border-box; padding: 10px 12px; border: 1px solid #94a3b8; border-radius: 4px; font-size: 14px; line-height: 1.5; resize: vertical;\">"
    + container.escapeExpression(((helper = (helper = lookupProperty(helpers,"initialPrompt") || (depth0 != null ? lookupProperty(depth0,"initialPrompt") : depth0)) != null ? helper : container.hooks.helperMissing),(typeof helper === "function" ? helper.call(depth0 != null ? depth0 : (container.nullContext || {}),{"name":"initialPrompt","hash":{},"loc":{"start":{"line":15,"column":179},"end":{"line":15,"column":196}}}) : helper)))
    + "</textarea>\n  </div>\n\n  <div style=\"display: flex; align-items: center; gap: 12px; margin-bottom: 14px;\">\n    <button type=\"button\"\n            class=\"ai-run-prompt-btn binf-btn binf-btn-primary\"\n            style=\"background-color: #0072aa; color: #fff; border: none; padding: 8px 18px; border-radius: 4px; font-weight: 600; cursor: pointer;\">\n      Run Prompt\n    </button>\n    <span class=\"ai-prompt-status\" style=\"font-size: 13px; color: #475569;\"></span>\n  </div>\n\n  <div class=\"ai-response-section\" style=\"display: none;\">\n    <div style=\"font-weight: 600; margin-bottom: 6px; color: #333;\">AI Response:</div>\n    <div class=\"ai-response-text-area\"\n         style=\"max-height: 280px; overflow-y: auto; background-color: #fff; border: 1px solid #ccd1d5; border-radius: 4px; padding: 14px; font-size: 14px; line-height: 1.6; color: #222; white-space: pre-wrap;\"></div>\n  </div>\n\n</div>\n";
}});
Handlebars.registerPartial('d2svaisummary_dialogs_impl_ai.custom.prompt.dialog', t);
return t;
});
/* END_TEMPLATE */
;

csui.define('d2svaisummary/dialogs/ai.custom.prompt.dialog.view',[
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


csui.define('d2svaisummary/commands/ai.custom.prompt.command',[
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


csui.define('bundles/d2svaisummary-bundle',[
  'd2svaisummary/utils/ai.helpers',
  'd2svaisummary/commands/node.actions.rules',
  'd2svaisummary/commands/ai.menu.root.command',
  'd2svaisummary/commands/ai.summary.command',
  'd2svaisummary/commands/ai.custom.prompt.command',
  'd2svaisummary/dialogs/ai.summary.dialog.view',
  'd2svaisummary/dialogs/ai.custom.prompt.dialog.view'
], {});

//# sourceMappingURL=d2svaisummary-bundle.js.map