# Troubleshooting Guide: D2 SmartView AI Summary

Quick reference for build, Maven, Tomcat deployment, and SmartView runtime issues.

---

## 1. Deleted `.m2` Folder / `mvn clean package` Fails

**Symptom:**
After deleting `C:\Users\<user>\.m2` (or on a fresh machine), `mvn clean package` fails to resolve or download Maven plugins (`maven-clean-plugin`, `maven-compiler-plugin`, etc.), or fails with SSL/PKIX errors behind a corporate proxy.

**Fix (PowerShell in VS Code Terminal):**
```powershell
# 1. Ensure Maven uses the Windows Root CA store (for corporate SSL proxies)
$env:JAVA_TOOL_OPTIONS = "-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT"
$env:MAVEN_OPTS = "-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT"

# 2. Clear any failed .lastUpdated markers from partial downloads
if (Test-Path "$env:USERPROFILE\.m2\repository") {
    Get-ChildItem "$env:USERPROFILE\.m2\repository" -Filter "*.lastUpdated" -Recurse -ErrorAction SilentlyContinue | Remove-Item -Force
}

# 3. Force Maven to re-download plugins and build
mvn -U clean package
```

**Alternative Fixes:**
* Run `.\setup-windows.bat` to automatically restore `.m2`, re-register `tools\d2sdk-maven-plugin-25.4.1.jar`, and run `mvn -U clean package`.
* **Skip building altogether:** If Maven Central is blocked on your network, [`dist/D2SV-AI-Summary-1.0.0.jar`](dist/D2SV-AI-Summary-1.0.0.jar) is already compiled and tracked in `origin/main`—pull and deploy it directly to Tomcat.

---

## 2. Fresh Clone: `Cannot find module 'fs-extra'`

**Symptom:**
Running `mvn clean package` on a freshly cloned repository fails in `init-npm` with:
`Error: Cannot find module 'fs-extra'` at `d2svaisummary.setup.js`.

**Cause:**
`node_modules/` is ignored by Git and must be installed once in the project root.

**Fix:**
```bash
npm install
mvn clean package
```

---

## 3. Red Banner: `Check the action name` (No Network or Console Logs)

**Symptom:**
Clicking **AI Summary** shows `[X] Check the action name` with no `/d2-generic-action-service` network call.

**Cause:**
`lib/src/d2/commands/call.service.js` checks whether the plugin ID (`d2svaisummary`) is registered in `ServerModuleCollection().getPluginModules()`. If `d2svaisummary-init.js` did not register `d2svaisummary-extensions.json`, validation aborts immediately.

**Verify in Browser Console:**
```javascript
require(['d2/sdk/models/module.collection'], function(m) {
  console.log("Registered plugins:", new m().getPluginModules().map(p => p.get('id')));
});
```

**Fix:**
Ensure [`d2svaisummary-init.js`](plugins/D2SV-AI-Summary/src/main/smartview/src/d2svaisummary-init.js) calls `sv.addExtension('d2svaisummary/d2svaisummary-extensions.json')` and the updated `dist/D2SV-AI-Summary-1.0.0.jar` is deployed to Tomcat.

---

## 4. `Uncaught ReferenceError: define is not defined` in `d2svaisummary-init.js`

**Cause:**
SmartView executes `*-init.js` scripts directly as raw `<script>` tags **before** RequireJS defines global `define()`.

**Fix:**
Keep [`d2svaisummary-init.js`](plugins/D2SV-AI-Summary/src/main/smartview/src/d2svaisummary-init.js) wrapped as an IIFE `(function () { 'use strict'; ... })();` using the global `sv` object.

---

## 5. `AI Summary` Menu Appears on Folders or Cabinets

**Fix:**
* Server-side (`MenuContextDelta.xml`): Must include `<condition class="com.emc.d2fs.dctm.ui.conditions.typeparts.IsDocument" equals="true" showifinvalid="false"/>`.
* Client-side (`ai.summary.command.js`): `enabled(status)` rejects containers, type `0` (folder), type `142` (cabinet), and type `141` (repository).

---

## 6. Dialog Shows `No summary returned.` / Console Logs `{summary: false}`

**Cause:**
D2FS `new Attribute()` defaults to `type = 0` (`DF_BOOLEAN`), causing D2 REST to coerce any non-`"true"` string into `false`.

**Fix:**
In [`AiSummaryAction.java`](plugins/D2SV-AI-Summary/src/main/java/com/opentext/d2/smartview/d2svaisummary/actions/AiSummaryAction.java), always create the return attribute via:
```java
AttributeUtils.createAttribute("summary", summaryResponseJson); // sets type = 2 (DF_STRING)
```

---

## 7. Tomcat Still Serves Old Code After Deploying New JAR

**Cause:**
Tomcat caches unpacked resources in `work/` and `temp/`, Windows locks open JARs in `WEB-INF/lib/` while Tomcat is running, or duplicate JARs exist in `WEB-INF/lib/`.

**Fix (Linux Tomcat):**
```bash
sudo systemctl stop tomcat
rm -f $TOMCAT_HOME/webapps/D2-Smartview/WEB-INF/lib/*Summary*.jar
rm -rf $TOMCAT_HOME/work/Catalina/localhost/D2-Smartview $TOMCAT_HOME/temp/*
cp dist/D2SV-AI-Summary-1.0.0.jar $TOMCAT_HOME/webapps/D2-Smartview/WEB-INF/lib/
chmod 644 $TOMCAT_HOME/webapps/D2-Smartview/WEB-INF/lib/D2SV-AI-Summary-1.0.0.jar
sudo systemctl start tomcat
```
Then hard-refresh the browser (`Ctrl + F5`) or verify directly via:
```javascript
fetch('/D2-Smartview/ui/d2svaisummary/d2svaisummary-init.js').then(r => r.text()).then(console.log);
```
