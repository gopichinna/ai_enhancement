# Architecture, Flow & Implementation Guide: `AI Summary` in D2 SmartView

Welcome to the **D2 SmartView AI Summary Enhancement** project (**OpenText D2 SmartView SDK 25.4.1 / Runtime 25.4.0**).

This document serves as the **master blueprint and runtime guide**. If you are opening this workspace in a new session or handing this off to another engineer, **everything you need to understand, customize, configure, build, deploy, and troubleshoot** this project is detailed here.

> **SDK & Platform Baseline:**
> * **D2 SmartView SDK Version:** `25.4.1` ([`pom.xml`](pom.xml) `<d2.version>25.4.1</d2.version>`)
> * **SmartView Web Core:** `@dctm/dctm-web-core` `25.4.4` / `smartui-grunt-support` `7.1.1`
> * **Documentum Platform:** DFC `25.4.0`, D2FS `25.4.0`, Spring `6.1.13`, Jakarta EE
> * **Target Web Application:** OpenText D2-Smartview on Apache Tomcat (Linux / Windows)
> * **Java & Build Tooling:** OpenJDK 17, Node v20 LTS, Apache Maven 3.8+

---

## 📚 Table of Contents
1. [Executive Overview & What This Project Does](#1-executive-overview--what-this-project-does)
2. [End-to-End Architecture Primer](#2-end-to-end-architecture-primer)
3. [Complete File & Class Reference](#3-complete-file--class-reference)
4. [Deep-Dive: How Every Component Works](#4-deep-dive-how-every-component-works)
5. [Visual Architecture & End-to-End Sequence Diagram](#5-visual-architecture--end-to-end-sequence-diagram)
6. [How to Configure & Update the Internal AI Endpoint](#6-how-to-configure--update-the-internal-ai-endpoint)
7. [Local Testing with Mock AI Server](#7-local-testing-with-mock-ai-server)
8. [Build & Packaging Workflow](#8-build--packaging-workflow)
9. [Deployment Guide (Linux Tomcat & Windows)](#9-deployment-guide-linux-tomcat--windows)
10. [Troubleshooting & Solved Framework Quirks](#10-troubleshooting--solved-framework-quirks)

---

## 1. Executive Overview & What This Project Does

This project delivers an enterprise **AI Summary** feature inside OpenText Documentum D2 SmartView:

1. **Smart `AI` Dropdown Menu (Document-Only):** When a user selects **exactly one document** in SmartView, the **`AI`** dropdown menu (`MenuAI.xml`) exposes 5 actions:
   * **Summarize** — Executive summary of the document
   * **Business Events** — Highlights key business events, milestones, and transactions
   * **Pending Actions** — Extracts open tasks, owners, deadlines, and follow-ups
   * **Find Anomaly** — Detects wrong dates, inconsistencies, contradictions, and missing fields
   * **Custom Query** — Interactive prompt modal protected by a **Document-Only Guardrail** (`PromptGuardrail.java`) that blocks unrelated/off-topic prompts before calling the AI service
2. **Hot-Reloaded Prompt Configuration (`ai-prompts.properties`):** Prompts 1–4 live in `ai-prompts.properties` and can be edited in `<TOMCAT_HOME>/conf/ai-prompts.properties` without rebuilding or restarting Tomcat.
3. **Server-Side Content Extraction:** `AiSummaryAction.java` + `DocumentTextExtractor.java` read `crtext` renditions or parse `.docx` / `.pdf` streams inside Tomcat via DFC (`IDfSysObject`).
4. **Internal AI POST & Map-Reduce:** Sends HTTP/1.1 POST calls (`Single-Pass` `≤ 60K` chars or parallel `Map-Reduce` `> 60K` chars) to `/execute` (`Bedrock Claude Opus 5.5`).
5. **Interactive Modal & Clipboard Copy:** Renders the response in a SmartUI `DialogView` with a modal-safe 1-click **Copy** button that works over plain HTTP.

---

## 2. End-to-End Architecture Primer

Documentum D2 SmartView is a **hybrid web application**:

```
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                                   BROWSER (FRONTEND)                                   │
│  • Frameworks : Backbone.js, Marionette.js, Handlebars (hbs!), RequireJS, jQuery       │
│  • Components : CommandModel (ai.summary.command.js) & DialogView (ai.summary.dialog)  │
│  • Bootstrap  : d2svaisummary-init.js (sv.bootHold, sv.addExtension, sv.addBundleIndex) │
└───────────────────────────────────────────┬────────────────────────────────────────────┘
                                            │ HTTP POST /d2-generic-action-service
                                            ▼
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                                   TOMCAT (BACKEND JAVA)                                │
│  • Frameworks : Spring WebMVC, D2FS (D2 Foundation Services), Documentum DFC           │
│  • Components : AiSummaryAction (IPluginAction), Java 17 HttpClient                    │
│  • Service    : D2ActionService -> executes execute(D2fsContext) via reflection        │
└───────────────────────────────────────────┬────────────────────────────────────────────┘
                                            │ HTTP POST (Internal Network / JSON)
                                            ▼
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                               INTERNAL AI SUMMARY SERVICE                              │
│  • Endpoints  : REST API accepting JSON payload {objectId, objectName, content}        │
│  • Response   : JSON payload {summary: "..."}                                          │
└────────────────────────────────────────────────────────────────────────────────────────┘
```

### Why Server-Side Content Extraction instead of Browser-Side?
1. **Network Performance:** Documents can be large (10MB–50MB+). Fetching them down to the user's browser just to re-upload them to an AI service is slow and consumes client bandwidth.
2. **CORS Avoidance:** Internal enterprise AI services typically do not expose permissive CORS headers to client browsers.
3. **Security & Secrets:** API tokens, internal endpoints, and credentials remain secure inside the Tomcat server container.
4. **Native DFC Access:** D2FS runs directly inside Documentum's authenticated context with full session management (`context.getSession()`).

---

## 3. Complete File & Class Reference

All plugin code is located in **`plugins/D2SV-AI-Summary`**:

| # | File Path | Type | Role & Responsibility |
|---|---|---|---|
| 1 | [`pom.xml`](pom.xml) | Root POM | Multi-module parent declaring cross-platform dynamic `${maven.multiModuleProjectDirectory}/lib` and system `npm` execution. |
| 2 | [`plugins/D2SV-AI-Summary/pom.xml`](plugins/D2SV-AI-Summary/pom.xml) | Submodule POM | Configures Antrun Grunt compile, resource bundling, and packaging into `dist/D2SV-AI-Summary-1.0.0.jar`. |
| 3 | [`src/main/resources/xml/unitymenu/MenuContextDelta.xml`](plugins/D2SV-AI-Summary/src/main/resources/xml/unitymenu/MenuContextDelta.xml) | XML Delta | Injects `<menuitem id="ai_menu" src="MenuAI">` into `MenuContext` with `IsDocument` condition. |
| 4 | [`src/main/resources/xml/unitymenu/MenuAI.xml`](plugins/D2SV-AI-Summary/src/main/resources/xml/unitymenu/MenuAI.xml) | XML Menu | Defines the 5 submenu items (`Summarize`, `Business Events`, `Pending Actions`, `Find Anomaly`, `Custom Query`). |
| 5 | [`src/main/resources/strings/menu/MenuContext/MenuContext_en.properties`](plugins/D2SV-AI-Summary/src/main/resources/strings/menu/MenuContext/MenuContext_en.properties) & [`MenuAI_en.properties`](plugins/D2SV-AI-Summary/src/main/resources/strings/menu/MenuAI/MenuAI_en.properties) | Properties | English labels for `AI` menu and its 5 submenu actions. |
| 6 | [`src/main/resources/ai-prompts.properties`](plugins/D2SV-AI-Summary/src/main/resources/ai-prompts.properties) | Properties | Externalizable prompt templates (`prompt.summarize`, `prompt.business_events`, `prompt.pending_actions`, `prompt.find_anomaly`). |
| 7 | [`src/main/java/.../actions/PromptConfigLoader.java`](plugins/D2SV-AI-Summary/src/main/java/com/opentext/d2/smartview/d2svaisummary/actions/PromptConfigLoader.java) | Java | Hot-reloads `ai-prompts.properties` from `<TOMCAT_HOME>/conf/` or `AI_PROMPTS_FILE`, falling back to classpath. |
| 8 | [`src/main/java/.../actions/PromptGuardrail.java`](plugins/D2SV-AI-Summary/src/main/java/com/opentext/d2/smartview/d2svaisummary/actions/PromptGuardrail.java) | Java | Blocks off-topic, coding, trivia, and prompt-injection custom queries before any AI call. |
| 9 | [`src/main/java/.../actions/DocumentTextExtractor.java`](plugins/D2SV-AI-Summary/src/main/java/com/opentext/d2/smartview/d2svaisummary/actions/DocumentTextExtractor.java) | Java | Extracts & normalizes text from `.docx` (OpenXML), `.pdf` (PDFBox via reflection or pure-Java fallback), and plain text streams. |
| 10 | [`src/main/java/.../actions/AiSummaryAction.java`](plugins/D2SV-AI-Summary/src/main/java/com/opentext/d2/smartview/d2svaisummary/actions/AiSummaryAction.java) | Java | Checks `crtext` / `DocumentTextExtractor`, runs Single-Pass or Map-Reduce chunked POSTs to `/execute`, and returns `DF_STRING`. |
| 11 | [`src/main/java/.../D2SVAiSummaryPlugin.java`](plugins/D2SV-AI-Summary/src/main/java/com/opentext/d2/smartview/d2svaisummary/D2SVAiSummaryPlugin.java) | Java | Implements `ID2fsPlugin` for runtime discovery by D2FS plugin manager. |
| 12 | [`src/main/resources/smartview/SmartView.properties`](plugins/D2SV-AI-Summary/src/main/resources/smartview/SmartView.properties) | Properties | Binds Java plugin to UI namespace `d2svaisummary` and bundle `d2svaisummary-bundle`. |
| 13 | [`src/main/smartview/src/d2svaisummary-init.js`](plugins/D2SV-AI-Summary/src/main/smartview/src/d2svaisummary-init.js) | JS Init Hook | Raw IIFE script loaded by SmartView on page boot to hold startup, register extensions, and register bundle index. |
| 14 | [`src/main/smartview/src/d2svaisummary-extensions.json`](plugins/D2SV-AI-Summary/src/main/smartview/src/d2svaisummary-extensions.json) | JSON | Registers `d2svaisummary` in `d2/sdk/models/module.collection`, `node.actions.rules`, and `commands`. |
| 15 | [`src/main/smartview/src/utils/ai.helpers.js`](plugins/D2SV-AI-Summary/src/main/smartview/src/utils/ai.helpers.js) | JS Util | Shared document-selection guard, response parser, and modal-safe clipboard copy (for plain HTTP). |
| 16 | [`src/main/smartview/src/commands/ai.summary.command.js`](plugins/D2SV-AI-Summary/src/main/smartview/src/commands/ai.summary.command.js) & [`ai.custom.prompt.command.js`](plugins/D2SV-AI-Summary/src/main/smartview/src/commands/ai.custom.prompt.command.js) | JS Commands | Handles submenu results and launches the interactive Custom Query dialog (`node.actions.rules.js`). |
| 17 | [`src/main/smartview/src/dialogs/ai.summary.dialog.view.js`](plugins/D2SV-AI-Summary/src/main/smartview/src/dialogs/ai.summary.dialog.view.js) & [`ai.custom.prompt.dialog.view.js`](plugins/D2SV-AI-Summary/src/main/smartview/src/dialogs/ai.custom.prompt.dialog.view.js) | Marionette Views | Controllers and Handlebars templates for result and Custom Query modals. |

---

## 4. Deep-Dive: How Every Component Works

### A. The `AI` Dropdown Menu & Submenu (`MenuContextDelta.xml` & `MenuAI.xml`)
```xml
<!-- MenuContextDelta.xml -->
<delta>
  <insert position-after="menuContextCopyLink">
    <menuitem id="ai_menu" src="MenuAI" promoted="true">
      <condition class="com.emc.d2fs.dctm.ui.conditions.typeparts.IsDocument" equals="true" showifinvalid="false"/>
    </menuitem>
  </insert>
</delta>
```
* `MenuAI.xml` defines 5 submenu items:
  1. `ai_summarize` (`promptKey="summarize"`)
  2. `ai_business_events` (`promptKey="business_events"`)
  3. `ai_pending_actions` (`promptKey="pending_actions"`)
  4. `ai_find_anomaly` (`promptKey="find_anomaly"`)
  5. `ai_custom_prompt` (`U4Publish` event `D2SV_AI_CUSTOM_PROMPT` → `ai.custom.prompt.command.js`)
* **`<condition class="...IsDocument" equals="true" showifinvalid="false"/>`**: Ensures the `AI` menu and its items only appear when a document is selected (never on folders or cabinets).

---

### B. The SmartView Bootstrap Lifecycle (`d2svaisummary-init.js`)
SmartView loads all plugin `*-init.js` files as raw `<script>` tags **before RequireJS (`define`) is placed in the global scope**.
```javascript
(function () {
  'use strict';
  console.log('[D2SV-AI-Summary] >>> d2svaisummary-init.js EXECUTING <<<');

  if (typeof sv === 'undefined') {
    return;
  }

  const { bootHold, addBundleIndex, addExtension, config } = sv;
  const promise = bootHold(); // Hold SmartView startup until extensions register

  addExtension('d2svaisummary/d2svaisummary-extensions.json');
  addBundleIndex(`${config.otherBundlesLocation}/d2svaisummary/bundles/d2svaisummary-index.js`);

  promise.resolve(); // Release startup
})();
```
* Calling `sv.addExtension('d2svaisummary/d2svaisummary-extensions.json')` registers `d2svaisummary` into `ServerModuleCollection`.
* If this registration does not occur, SmartView's `call.service.js` rejects execution with `ActionNameCheck: "Check the action name"`.

---

### C. The Server-Side Action & Document Extraction (`AiSummaryAction.java` & `DocumentTextExtractor.java`)
1. **Text Extraction (`crtext` → `DocumentTextExtractor`):**
   * First checks `sysObject.getContentEx("crtext", 0)` for a Documentum CTS/xPlore plain-text rendition.
   * Otherwise reads `sysObject.getContent()` (up to 25 MB) and extracts clean text:
     * **`.docx`**: Pure-JDK `ZipInputStream` + XXE-safe XML parser reading `word/document.xml`, headers, footers, and tables.
     * **`.pdf`**: Uses Apache PDFBox (`PDDocument` + `PDFTextStripper`) via reflection if present on Tomcat's classpath, with a built-in pure-Java `FlateDecode` stream fallback.
   * Normalizes whitespace and control characters to minimize token usage.
2. **Enterprise Map-Reduce Summarization:**
   * **Single-Pass (`≤ 60,000` chars):** Sends 1 POST request to `/execute` with the Legal Executive Summary prompt.
   * **Map-Reduce (`> 60,000` chars):** Splits text on paragraph/sentence boundaries into `50,000`-char chunks (`500`-char overlap, max 10 chunks), runs up to 3 parallel Map POST calls, and synthesizes them with 1 final Reduce POST call.
3. **Typed Return Attribute:** Uses `AttributeUtils.createAttribute("summary", summaryResponseJson)` (`type = 2 / DF_STRING`) so D2 REST never coerces the JSON string into a `Boolean` (`false`).

---

### D. The Frontend Command Handler (`ai.summary.command.js`)
```javascript
var AiSummaryCommand = CommandModel.extend({
  defaults: {
    signature: 'AiSummary',
    command_key: 'AiSummary',
    scope: 'single'
  },

  // Evaluated continuously by SmartView to enable/disable button
  enabled: function (status) {
    var nodes = CommandHelper.getAtLeastOneNode(status);
    if (!nodes || nodes.length !== 1) { return false; }
    var node = nodes.at ? nodes.at(0) : (nodes.models ? nodes.models[0] : nodes[0]);
    
    // Strictly exclude folders (type 0), cabinets (type 142), repositories (type 141)
    var nodeType = node.get('type');
    if (nodeType === 0 || nodeType === 142 || nodeType === 141 || node.get('container') === true) {
      return false;
    }
    return nodeType == 144 || nodeType === Constants.Types.DOCUMENT || node.get('container') === false;
  },

  // Receives status.data from Tomcat backend
  execute: function (status) {
    var rawSummary = status && status.data && status.data.summary ? status.data.summary : 'No summary returned.';
    var displayText = rawSummary;
    try {
      var parsed = JSON.parse(rawSummary);
      if (parsed.text) { displayText = parsed.text; }
      else if (parsed.summary) { displayText = parsed.summary; }
      else if (parsed.response) { displayText = parsed.response; }
    } catch (e) {}

    var dialog = new DialogView({
      title: 'AI Summary',
      largeSize: true,
      view: new AiSummaryDialogView({ objectName: objectName, summaryText: displayText }),
      buttons: [
        {
          id: 'copyBtn',
          label: 'Copy Summary',
          variant: 'primary',
          click: function () {
            navigator.clipboard.writeText(displayText);
            GlobalMessage.showMessage('success', 'Summary copied to clipboard!');
          }
        },
        { id: 'closeBtn', label: 'Close', close: true }
      ]
    });
    dialog.show();
  }
});
```

---

## 5. Visual Architecture & End-to-End Sequence Diagram

```mermaid
sequenceDiagram
    autonumber
    actor User as End User (Browser)
    participant UI as SmartView UI
    participant CS as CallService.js
    participant D2FS as Tomcat (D2ActionService)
    participant Java as AiSummaryAction.java
    participant DCTM as Documentum Filestore (DFC)
    participant AI as Internal AI Service

    User->>UI: Selects 1 Document
    UI->>UI: ai.summary.command:enabled() -> returns true
    User->>UI: Clicks "AI Summary"
    UI->>CS: Dispatches D2-CallService
    CS->>D2FS: POST /d2-generic-action-service (objectId, eService, eMethod)
    D2FS->>Java: Invokes AiSummaryAction.execute(context)
    Java->>DCTM: sysObject.getContentEx("crtext", 0) or getContent()
    DCTM-->>Java: Returns DOCX/PDF/text stream
    Java->>Java: DocumentTextExtractor extracts & normalizes text
    Java->>AI: POST /execute (Single-Pass <=60k chars, or Map-Reduce >60k chars)
    alt AI Service Online
        AI-->>Java: HTTP 200 OK {"text": "Executive summary...", "documentId": "..."}
    else AI Service Offline
        Java->>Java: Generates fallback diagnostic summary
    end
    Java-->>D2FS: Returns List<Attribute> with DF_STRING ("summary")
    D2FS-->>CS: HTTP 200 OK with response properties
    CS->>UI: Invokes ai.summary.command:execute(status)
    UI->>User: Displays interactive AI Summary modal with [Copy Summary]
```

---

## 6. How to Configure & Update the Internal AI Endpoint

In [`AiSummaryAction.java`](plugins/D2SV-AI-Summary/src/main/java/com/opentext/d2/smartview/d2svaisummary/actions/AiSummaryAction.java), the AI endpoint and credentials are resolved dynamically in this order of precedence:

1. **Java System Property** (`-Dai.service.url`, `-Dai.user.id`, `-Dai.jwt.token`, `-Dai.system.name`, `-Dai.model`)
2. **Environment Variable** (`AI_SERVICE_URL`, `AI_USER_ID`, `AI_JWT_TOKEN`, `AI_SYSTEM_NAME`, `AI_MODEL`)
3. **Defaults:**
   * `AI_SERVICE_URL`: `http://10.176.135.247:8010/execute`
   * `AI_SYSTEM_NAME`: `Legal`
   * `AI_MODEL`: `Bedrock Claude Opus 5.5`

### Method 1: Environment Variables (Recommended for Linux Tomcat)
In your Linux Tomcat's `bin/setenv.sh` (or systemd unit file), **never commit `userId` or `jwtToken` to Git**:
```bash
export AI_SERVICE_URL="http://10.176.135.247:8010/execute"
export AI_USER_ID="your-user-id"
export AI_JWT_TOKEN="your-jwt-token"
# Optional overrides:
# export AI_SYSTEM_NAME="Legal"
# export AI_MODEL="Bedrock Claude Opus 5.5"
```

### Method 2: Tomcat JVM Arguments (`CATALINA_OPTS`)
In Tomcat's `bin/setenv.sh` (Linux) or `bin/setenv.bat` (Windows):
```bash
# Linux (setenv.sh)
CATALINA_OPTS="$CATALINA_OPTS -Dai.service.url=http://10.176.135.247:8010/execute -Dai.user.id=your-user-id -Dai.jwt.token=your-jwt-token"

# Windows (setenv.bat)
set "CATALINA_OPTS=%CATALINA_OPTS% -Dai.service.url=http://10.176.135.247:8010/execute -Dai.user.id=your-user-id -Dai.jwt.token=your-jwt-token"
```

### Method 3: Hot-Reloaded Prompts File (No Rebuild or Tomcat Restart)
To tweak any of the 4 built-in prompts (`prompt.summarize`, `prompt.business_events`, `prompt.pending_actions`, `prompt.find_anomaly`) without rebuilding the JAR or restarting Tomcat:
1. Copy [`ai-prompts.properties`](plugins/D2SV-AI-Summary/src/main/resources/ai-prompts.properties) to **`<TOMCAT_HOME>/conf/ai-prompts.properties`** (or set `-Dai.prompts.file=/path/to/ai-prompts.properties` / env var `AI_PROMPTS_FILE`).
2. Edit and save the file—`PromptConfigLoader.java` reads the external file on every request.

### Expected Request Payload Sent to `/execute`:
```json
{
  "corelationId": "<generated-uuid>",
  "systemName": "Legal",
  "userId": "<from AI_USER_ID>",
  "jwtToken": "<from AI_JWT_TOKEN>",
  "text": "<extracted clean text from DOCX/PDF>",
  "prompt": "Provide a clear, concise executive summary of the document content provided...",
  "documentId": "090bab418280503ca0",
  "model": "Bedrock Claude Opus 5.5"
}
```

### Expected Response Payload from `/execute`:
```json
{
  "corelationId": "121",
  "text": "1. **Executive Overview**\n...",
  "caseId": null,
  "status": "Success",
  "documentId": "090bab418280503ca0"
}
```

---

## 7. Local Testing with Mock AI Server

We provide a lightweight Python mock server script: [`mock_ai_server.py`](mock_ai_server.py).

### Running the mock server:
```bash
python3 mock_ai_server.py
```
* Starts on `http://localhost:5000/api/summarize`.
* When you click **AI Summary** in SmartView, the terminal logs the document ID, document name, and extracted content length, and returns a formatted JSON summary.

---

## 8. Build & Packaging Workflow

### Prerequisites:
1. Java 17 JDK
2. Node.js v20 LTS
3. Apache Maven 3.8+

### Initial Setup (One time on a fresh clone):
```bash
# Install root tools & Grunt dependencies
npm install
```

### Build Command:
```bash
mvn clean package
```

### What Maven Does:
1. **`init-npm`**: Runs `npm run setup` in `src/main/smartview`, ensuring symlinks to `lib` and `node_modules`.
2. **`npm-run-build`**: Grunt compiles Handlebars templates, bundles RequireJS modules, and outputs to `out-release/`.
3. **`maven-compiler-plugin`**: Compiles `AiSummaryAction.java` and related plugin classes against DFC & D2FS APIs.
4. **`maven-jar-plugin`**: Packages Java classes, XML deltas, properties, and compiled SmartView bundles into **`dist/D2SV-AI-Summary-1.0.0.jar`**.

---

## 9. Deployment Guide (Linux Tomcat & Windows)

### Deploying to Linux Tomcat:
```bash
# 1. Stop Tomcat
sudo systemctl stop tomcat  # or $TOMCAT_HOME/bin/shutdown.sh

# 2. Clear old JARs and Tomcat work cache
rm -f $TOMCAT_HOME/webapps/D2-Smartview/WEB-INF/lib/*Summary*.jar
rm -rf $TOMCAT_HOME/work/Catalina/localhost/D2-Smartview
rm -rf $TOMCAT_HOME/temp/*

# 3. Copy new JAR
cp dist/D2SV-AI-Summary-1.0.0.jar $TOMCAT_HOME/webapps/D2-Smartview/WEB-INF/lib/
chmod 644 $TOMCAT_HOME/webapps/D2-Smartview/WEB-INF/lib/D2SV-AI-Summary-1.0.0.jar

# 4. Start Tomcat
sudo systemctl start tomcat  # or $TOMCAT_HOME/bin/startup.sh
```

### Browser Verification:
1. Open Firefox or Chrome and press **`Ctrl + F5`** (hard refresh).
2. Open Console (`F12`), paste this check:
   ```javascript
   fetch('/D2-Smartview/ui/d2svaisummary/d2svaisummary-init.js').then(r => r.text()).then(t => console.warn(t.slice(0, 100)));
   ```
   It should display `[D2SV-AI-Summary] >>> d2svaisummary-init.js EXECUTING <<<`.
3. Select any document and click **AI Summary**.

---

## 10. Troubleshooting & Solved Framework Quirks

| Issue | Root Cause | Solution Implemented |
|---|---|---|
| **`Check the action name`** banner | `call.service.js` checks if the module prefix (`d2svaisummary`) is registered in `ServerModuleCollection`. If unregistered, it halts before network/console execution. | `d2svaisummary-init.js` calls `sv.addExtension('d2svaisummary/d2svaisummary-extensions.json')` during page boot. |
| **`ReferenceError: define is not defined`** | SmartView executes `*-init.js` scripts directly via raw `<script>` tags before RequireJS is loaded. | Converted `d2svaisummary-init.js` into a self-executing IIFE `(function() { ... })()`. |
| **Menu appeared on Folders & Cabinets** | D2 menu deltas attach to all nodes by default unless restricted. | Added `<condition class="com.emc.d2fs.dctm.ui.conditions.typeparts.IsDocument" equals="true" showifinvalid="false"/>` to `MenuContextDelta.xml`. |
| **`Raw status.data: {summary: false}`** / **"No summary returned"** | D2FS `Attribute` defaults to data type `0` (`DF_BOOLEAN`). D2 REST automatically converted the summary text into a boolean `false`. | Switched to `AttributeUtils.createAttribute("summary", summaryResult)`, which sets `type = 2` (`DF_STRING`). |
| **`Cannot find module 'fs-extra'` on build** | Fresh `git clone` does not contain `node_modules` (`.gitignore`). | Run `npm install` in the project root directory before running `mvn clean package`. |
| **Stale JAR deployed in Tomcat** | Windows locks JAR files while Tomcat is running; Tomcat on Linux/Windows caches servlets in `work/Catalina/localhost/D2-Smartview`. | Stop Tomcat first, delete `work/Catalina/localhost/D2-Smartview`, and replace the JAR. |
| **`error encountered while processing the POM`** | Parent POM had hardcoded path in `<lib.path>`. | Updated to dynamic `${maven.multiModuleProjectDirectory}/lib` in `pom.xml`. |

---

*Master guide updated and verified.*
