package com.opentext.d2.smartview.d2svaisummary.actions;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Loads AI prompt templates from an external properties file (hot-reloaded on each request
 * so prompts can be tweaked without rebuilding or restarting Tomcat), falling back to the
 * bundled classpath /ai-prompts.properties.
 */
public final class PromptConfigLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(PromptConfigLoader.class);
    private static final String CLASSPATH_RESOURCE = "/ai-prompts.properties";

    private PromptConfigLoader() {
    }

    public static String getPrompt(String promptKey) {
        String key = (promptKey != null && !promptKey.trim().isEmpty())
                ? "prompt." + promptKey.trim().toLowerCase()
                : "prompt.summarize";

        Properties props = loadProperties();
        String value = props.getProperty(key);
        if (value == null || value.trim().isEmpty()) {
            value = props.getProperty("prompt.summarize", "Provide a clear, concise executive summary of the document.");
        }
        return value.trim();
    }

    private static Properties loadProperties() {
        Properties props = new Properties();

        // 1. Load bundled classpath defaults first
        try (InputStream is = PromptConfigLoader.class.getResourceAsStream(CLASSPATH_RESOURCE)) {
            if (is != null) {
                props.load(new InputStreamReader(is, StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            LOGGER.warn("PromptConfigLoader: Failed to load classpath {}: {}", CLASSPATH_RESOURCE, e.getMessage());
        }

        // 2. Overlay external file if present (hot-reloaded on every call, zero restart needed)
        File externalFile = resolveExternalFile();
        if (externalFile != null && externalFile.isFile() && externalFile.canRead()) {
            try (InputStream fis = new FileInputStream(externalFile)) {
                props.load(new InputStreamReader(fis, StandardCharsets.UTF_8));
                LOGGER.debug("PromptConfigLoader: Loaded external prompts from {}", externalFile.getAbsolutePath());
            } catch (Exception e) {
                LOGGER.warn("PromptConfigLoader: Failed to read external prompts file {}: {}",
                        externalFile.getAbsolutePath(), e.getMessage());
            }
        }

        return props;
    }

    private static File resolveExternalFile() {
        String explicit = System.getProperty("ai.prompts.file");
        if (explicit == null || explicit.trim().isEmpty()) {
            explicit = System.getenv("AI_PROMPTS_FILE");
        }
        if (explicit != null && !explicit.trim().isEmpty()) {
            return new File(explicit.trim());
        }

        String catalinaBase = System.getProperty("catalina.base");
        if (catalinaBase != null && !catalinaBase.trim().isEmpty()) {
            File confFile = new File(catalinaBase, "conf/ai-prompts.properties");
            if (confFile.isFile()) {
                return confFile;
            }
        }

        String catalinaHome = System.getProperty("catalina.home");
        if (catalinaHome != null && !catalinaHome.trim().isEmpty()) {
            File confFile = new File(catalinaHome, "conf/ai-prompts.properties");
            if (confFile.isFile()) {
                return confFile;
            }
        }

        return null;
    }
}
