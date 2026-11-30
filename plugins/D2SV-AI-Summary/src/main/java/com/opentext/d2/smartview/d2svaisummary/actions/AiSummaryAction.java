package com.opentext.d2.smartview.d2svaisummary.actions;

import com.documentum.fc.client.IDfSysObject;
import com.emc.d2fs.dctm.plugin.IPluginAction;
import com.emc.d2fs.dctm.web.services.D2fsContext;
import com.emc.d2fs.models.attribute.Attribute;
import com.emc.d2fs.utils.AttributeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AiSummaryAction implements IPluginAction {

    private static final Logger LOGGER = LoggerFactory.getLogger(AiSummaryAction.class);

    // Chunking thresholds for enterprise Map-Reduce summarization
    private static final int SINGLE_PASS_MAX_CHARS = 60_000;
    private static final int CHUNK_SIZE_CHARS = 50_000;
    private static final int CHUNK_OVERLAP_CHARS = 500;
    private static final int MAX_CHUNKS = 10;
    private static final int MAX_PARALLEL_CALLS = 3;

    private static final String EXECUTIVE_SUMMARY_PROMPT =
            "Provide a clear, concise executive summary of the document content provided.";

    private static String resolveDialogTitle(String promptKey) {
        if (promptKey == null) {
            return "AI Summary";
        }
        switch (promptKey.trim().toLowerCase()) {
            case "business_events": return "AI Business Events";
            case "pending_actions": return "AI Pending Actions";
            case "find_anomaly":    return "AI Find Anomaly";
            case "summarize":
            default:                return "AI Summary";
        }
    }

    private static String getConfig(String sysProp, String envVar, String defaultVal) {
        String val = System.getProperty(sysProp);
        if (val == null || val.trim().isEmpty()) {
            val = System.getenv(envVar);
        }
        if (val == null || val.trim().isEmpty()) {
            val = defaultVal;
        }
        return val.trim();
    }

    // Called by D2ActionService via reflection for U4Generic dynamic actions
    public List<Attribute> execute(D2fsContext context) throws Exception {
        List<Attribute> returnAttributes = new ArrayList<>();

        IDfSysObject sysObject = (IDfSysObject) context.getFirstObject();
        if (sysObject == null) {
            LOGGER.error("AiSummaryAction: No document found in context.");
            returnAttributes.add(AttributeUtils.createAttribute("summary", "{\"text\":\"No document found in context.\"}"));
            return returnAttributes;
        }

        String objectName = sysObject.getObjectName();
        String objectId = sysObject.getObjectId().getId();
        String contentType = sysObject.getContentType();
        LOGGER.info("AiSummaryAction: Processing [{}] (ID: {}, format: {})", objectName, objectId, contentType);

        // 1. Extract clean text: prefer Documentum 'crtext' rendition if available, else parse DOCX/PDF stream
        String extractedText = "";
        try (InputStream crtextStream = sysObject.getContentEx("crtext", 0)) {
            if (crtextStream != null) {
                extractedText = DocumentTextExtractor.extract(crtextStream, objectName + ".txt", "crtext");
                LOGGER.info("AiSummaryAction: Extracted {} chars from 'crtext' rendition for [{}]", extractedText.length(), objectId);
            }
        } catch (Exception ignored) {
            // No crtext rendition available; fall back to primary content stream
        }

        if (extractedText.isEmpty()) {
            try (InputStream inputStream = sysObject.getContent()) {
                extractedText = DocumentTextExtractor.extract(inputStream, objectName, contentType);
                LOGGER.info("AiSummaryAction: Extracted {} chars from primary stream ({}) for [{}]", extractedText.length(), contentType, objectId);
            } catch (Exception e) {
                LOGGER.warn("Could not extract document content for [{}]: {}", objectId, e.getMessage(), e);
            }
        }

        if (extractedText.isEmpty()) {
            String emptyMsg = "No readable text could be extracted from \"" + objectName + "\" (ID: " + objectId + "). " +
                    "If this is a scanned/image-only PDF, OCR is required before summarization.";
            returnAttributes.add(AttributeUtils.createAttribute("summary", "{\"text\":\"" + escapeJson(emptyMsg) + "\"}"));
            return returnAttributes;
        }

        String customPrompt = null;
        String promptKey = "summarize";
        try {
            if (context.getParameterParser() != null) {
                customPrompt = context.getParameterParser().getStringParameter("customPrompt");
                String keyParam = context.getParameterParser().getStringParameter("promptKey");
                if (keyParam != null && !keyParam.trim().isEmpty()) {
                    promptKey = keyParam.trim();
                }
            }
        } catch (Exception ignored) {
            // Parameter not provided; use defaults
        }

        boolean isCustom = (customPrompt != null && !customPrompt.trim().isEmpty());
        if (isCustom && !PromptGuardrail.isDocumentRelated(customPrompt, extractedText, objectName)) {
            LOGGER.warn("AiSummaryAction: Blocked off-topic/unrelated custom prompt for [{}]: {}", objectId, customPrompt);
            String rejectedMsg = "Prompt ignored: Only questions or instructions related to the selected document (\"" +
                    objectName + "\") are allowed. Unrelated prompts are not sent to the AI.";
            returnAttributes.add(AttributeUtils.createAttribute("summary", "{\"text\":\"" + escapeJson(rejectedMsg) + "\"}"));
            return returnAttributes;
        }

        String activePrompt = isCustom
                ? PromptGuardrail.wrapGroundedPrompt(customPrompt)
                : PromptConfigLoader.getPrompt(promptKey);
        String dialogTitle = isCustom ? "AI Custom Query" : resolveDialogTitle(promptKey);
        // Include promptKey/hash in documentId so the AI gateway's documentId cache
        // does not return Summarize's cached response for Business Events, Pending Actions, etc.
        String aiDocumentId = isCustom
                ? objectId + "_custom_" + Integer.toHexString(customPrompt.trim().hashCode())
                : objectId + "_" + promptKey.trim().toLowerCase();

        // 2. Summarize via Single-Pass or Map-Reduce depending on document size
        String aiServiceUrl = getConfig("ai.service.url", "AI_SERVICE_URL", "http://10.176.135.247:8010/execute");
        String systemName = getConfig("ai.system.name", "AI_SYSTEM_NAME", "Legal");
        String userId = getConfig("ai.user.id", "AI_USER_ID", "");
        String jwtToken = getConfig("ai.jwt.token", "AI_JWT_TOKEN", "");
        String model = getConfig("ai.model", "AI_MODEL", "Bedrock Claude Opus 5.5");

        // Force HTTP/1.1 because Java 17 HttpClient's default HTTP/2 (h2c) upgrade
        // causes FastAPI/Uvicorn servers to drop the POST body (422 body: null).
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(15))
                .build();

        String summaryResponseJson;
        try {
            if (extractedText.length() <= SINGLE_PASS_MAX_CHARS) {
                LOGGER.info("AiSummaryAction: Single-pass execution ({} chars, customPrompt={}, aiDocId={})",
                        extractedText.length(), isCustom, aiDocumentId);
                summaryResponseJson = callAiExecute(
                        client, aiServiceUrl, systemName, userId, jwtToken, model,
                        aiDocumentId, extractedText, activePrompt
                );
            } else {
                LOGGER.info("AiSummaryAction: Map-Reduce execution ({} chars, customPrompt={}, aiDocId={})",
                        extractedText.length(), isCustom, aiDocumentId);
                summaryResponseJson = summarizeWithMapReduce(
                        client, aiServiceUrl, systemName, userId, jwtToken, model,
                        aiDocumentId, objectName, extractedText, activePrompt
                );
            }
        } catch (Exception ex) {
            LOGGER.error("Error communicating with AI Service at [{}]", aiServiceUrl, ex);
            String fallback = "[Document Extracted Successfully]\n\n" +
                    "• Document: " + objectName + "\n" +
                    "• Document ID: " + objectId + "\n" +
                    "• Format: " + contentType + "\n" +
                    "• Extracted Text: " + extractedText.length() + " characters\n\n" +
                    "Note: AI Service (" + aiServiceUrl + ") returned an error: " + ex.getMessage();
            summaryResponseJson = "{\"text\":\"" + escapeJson(fallback) + "\"}";
        }

        returnAttributes.add(AttributeUtils.createAttribute("summary", summaryResponseJson));
        returnAttributes.add(AttributeUtils.createAttribute("title", dialogTitle));
        return returnAttributes;
    }

    private String summarizeWithMapReduce(
            HttpClient client, String aiServiceUrl, String systemName,
            String userId, String jwtToken, String model,
            String objectId, String objectName, String fullText, String finalPrompt) throws Exception {

        List<String> chunks = chunkText(fullText, CHUNK_SIZE_CHARS, CHUNK_OVERLAP_CHARS, MAX_CHUNKS);
        int totalChunks = chunks.size();
        boolean truncated = fullText.length() > (MAX_CHUNKS * CHUNK_SIZE_CHARS);

        ExecutorService pool = Executors.newFixedThreadPool(Math.min(MAX_PARALLEL_CALLS, totalChunks));
        try {
            List<CompletableFuture<String>> futures = new ArrayList<>();
            for (int i = 0; i < totalChunks; i++) {
                final int partNum = i + 1;
                final String chunk = chunks.get(i);
                final String mapPrompt = String.format(
                        "You are summarizing Section %d of %d of document \"%s\". " +
                        "Extract all key facts, legal/compliance findings, obligations, action items, dates, and risks from this section concisely in bullet points.",
                        partNum, totalChunks, objectName
                );
                futures.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        String respJson = callAiExecute(
                                client, aiServiceUrl, systemName, userId, jwtToken, model,
                                objectId + "_part" + partNum, chunk, mapPrompt
                        );
                        return extractJsonStringField(respJson, "text");
                    } catch (Exception e) {
                        throw new RuntimeException("Section " + partNum + " failed: " + e.getMessage(), e);
                    }
                }, pool));
            }

            StringBuilder combinedSummaries = new StringBuilder();
            for (int i = 0; i < futures.size(); i++) {
                String sectionSummary = futures.get(i).join();
                combinedSummaries.append("=== Section ").append(i + 1).append(" of ").append(totalChunks).append(" ===\n")
                        .append(sectionSummary).append("\n\n");
            }

            if (truncated) {
                combinedSummaries.append("[Note: Document exceeded ").append(MAX_CHUNKS)
                        .append(" sections; only the first ").append(MAX_CHUNKS * CHUNK_SIZE_CHARS)
                        .append(" characters were analyzed.]\n");
            }

            String reducePrompt = "Below are section-by-section summaries of a large document. " +
                    "Use them to answer/fulfill the following instruction accurately without redundancy:\n\n" +
                    finalPrompt;

            return callAiExecute(
                    client, aiServiceUrl, systemName, userId, jwtToken, model,
                    objectId, combinedSummaries.toString(), reducePrompt
            );
        } finally {
            pool.shutdown();
        }
    }

    private String callAiExecute(
            HttpClient client, String aiServiceUrl, String systemName,
            String userId, String jwtToken, String model,
            String documentId, String text, String prompt) throws Exception {

        String correlationId = UUID.randomUUID().toString();
        String jsonPayload = String.format(
                "{\"corelationId\":\"%s\",\"systemName\":\"%s\",\"userId\":\"%s\",\"jwtToken\":\"%s\"," +
                "\"text\":\"%s\",\"prompt\":\"%s\",\"documentId\":\"%s\",\"model\":\"%s\"}",
                escapeJson(correlationId),
                escapeJson(systemName),
                escapeJson(userId),
                escapeJson(jwtToken),
                escapeJson(text),
                escapeJson(prompt),
                escapeJson(documentId),
                escapeJson(model)
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(aiServiceUrl))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(120))
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            return response.body();
        }
        throw new RuntimeException("HTTP " + response.statusCode() + ": " + response.body());
    }

    static List<String> chunkText(String text, int chunkSize, int overlap, int maxChunks) {
        List<String> chunks = new ArrayList<>();
        int start = 0;
        int len = text.length();

        while (start < len && chunks.size() < maxChunks) {
            int end = Math.min(start + chunkSize, len);
            if (end < len) {
                int breakPos = text.lastIndexOf("\n\n", end);
                if (breakPos <= start + (chunkSize / 2)) {
                    breakPos = text.lastIndexOf('\n', end);
                }
                if (breakPos <= start + (chunkSize / 2)) {
                    breakPos = text.lastIndexOf(". ", end);
                }
                if (breakPos > start + (chunkSize / 2)) {
                    end = breakPos + 1;
                }
            }
            chunks.add(text.substring(start, end).trim());
            if (end >= len) {
                break;
            }
            start = Math.max(end - overlap, start + 1);
        }
        return chunks;
    }

    static String extractJsonStringField(String json, String fieldName) {
        if (json == null) {
            return "";
        }
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(fieldName) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
        Matcher matcher = pattern.matcher(json);
        if (matcher.find()) {
            return unescapeJson(matcher.group(1));
        }
        return json;
    }

    private static String unescapeJson(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                switch (next) {
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        if (i + 4 < s.length()) {
                            sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                            i += 4;
                        }
                        break;
                    default: sb.append(next); break;
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (ch < ' ') {
                        String hex = "000" + Integer.toHexString(ch);
                        sb.append("\\u").append(hex.substring(hex.length() - 4));
                    } else {
                        sb.append(ch);
                    }
                    break;
            }
        }
        return sb.toString();
    }
}
