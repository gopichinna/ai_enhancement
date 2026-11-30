define([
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
