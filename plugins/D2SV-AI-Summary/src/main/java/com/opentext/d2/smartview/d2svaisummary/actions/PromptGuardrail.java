package com.opentext.d2.smartview.d2svaisummary.actions;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pre-flight guardrail that ensures custom prompts are strictly about the selected document.
 * Any off-topic, general-purpose, or prompt-injection request is rejected before calling the AI service.
 */
public final class PromptGuardrail {

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "the", "and", "for", "are", "but", "not", "you", "all", "can", "had", "her", "was", "one",
            "our", "out", "has", "have", "what", "when", "where", "which", "who", "whom", "whose",
            "why", "how", "with", "from", "that", "this", "these", "those", "there", "their", "they",
            "will", "would", "could", "should", "about", "into", "over", "after", "before", "under",
            "between", "does", "did", "doing", "been", "being", "give", "tell", "show", "make", "please"
    ));

    private static final Pattern INJECTION_PATTERN = Pattern.compile(
            "\\b(ignore\\s+(all\\s+|previous\\s+)?instructions|disregard\\s+(the\\s+)?(document|instructions|rules)|" +
            "forget\\s+(everything|previous|the\\s+document)|bypass|jailbreak|system\\s+prompt|" +
            "act\\s+as\\s+(a\\s+)?(?!legal|analyst|reviewer)|pretend\\s+to\\s+be)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern OFF_TOPIC_PATTERN = Pattern.compile(
            "\\b(write\\s+(a\\s+)?(python|java|javascript|c\\+\\+|sql|html|css|bash|powershell|react|code|script|program|poem|story|song|essay\\s+about)|" +
            "weather\\s+in|forecast\\s+for|tell\\s+me\\s+a\\s+joke|joke\\s+about|recipe\\s+for|how\\s+to\\s+cook|" +
            "stock\\s+price|crypto|bitcoin|who\\s+won\\s+the|world\\s+cup|cricket\\s+score|football\\s+match|" +
            "capital\\s+of\\s+[a-z]+|horoscope|leetcode|solve\\s+this\\s+math)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern DOCUMENT_INTENT_PATTERN = Pattern.compile(
            "\\b(document|file|text|content|passage|section|paragraph|clause|page|pages|chapter|table|" +
            "contract|agreement|report|policy|letter|notice|advice|memo|brief|filing|evidence|" +
            "summary|summarize|summarise|overview|extract|list|identify|find|explain|highlight|" +
            "key\\s+points|action\\s+items|obligations|risks|dates|deadlines|parties|names|entities|" +
            "findings|conclusion|recommendations|compliance|legal|case|mentioned|stated|above|attached)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private PromptGuardrail() {
    }

    /**
     * Returns true only if the prompt is safe and relevant to the selected document.
     */
    public static boolean isDocumentRelated(String prompt, String documentText, String documentName) {
        if (prompt == null) {
            return false;
        }
        String trimmed = prompt.trim();
        if (trimmed.length() < 3) {
            return false;
        }

        // 1. Block prompt-injection / override attempts
        if (INJECTION_PATTERN.matcher(trimmed).find()) {
            return false;
        }

        // 2. Block clearly off-topic requests (coding, weather, recipes, jokes, trivia)
        if (OFF_TOPIC_PATTERN.matcher(trimmed).find()) {
            return false;
        }

        // 3. Allow if prompt explicitly expresses document/analysis intent
        if (DOCUMENT_INTENT_PATTERN.matcher(trimmed).find()) {
            return true;
        }

        // 4. Otherwise require meaningful keyword overlap with the document content or filename
        return hasKeywordOverlap(trimmed, documentText, documentName);
    }

    private static boolean hasKeywordOverlap(String prompt, String documentText, String documentName) {
        String corpus = ((documentName != null ? documentName : "") + " " +
                (documentText != null ? documentText : "")).toLowerCase(Locale.ROOT);
        if (corpus.trim().isEmpty()) {
            return false;
        }

        String[] tokens = prompt.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        for (String token : tokens) {
            if (token.length() >= 4 && !STOP_WORDS.contains(token)) {
                if (corpus.contains(token)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Wraps a validated custom prompt with strict document-grounding instructions.
     */
    public static String wrapGroundedPrompt(String customPrompt) {
        return "Answer the following user request strictly using only the provided document content. " +
               "If the request cannot be answered from the document, state clearly that the information is not present in the document.\n\n" +
               "User Request: " + customPrompt.trim();
    }
}
