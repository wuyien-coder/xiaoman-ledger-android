package com.xiaoman.ledger.ai;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class ModelProviderTest {
    @Test
    public void builtInProvidersHaveOpenAiCompatibleDefaults() {
        assertEquals("https://api.deepseek.com", ModelProvider.DEEPSEEK.getDefaultBaseUrl());
        assertEquals("deepseek-flash", ModelProvider.DEEPSEEK.getDefaultModel());
        assertTrue(ModelProvider.QWEN.getDefaultBaseUrl().contains("/compatible-mode/v1"));
        assertEquals("qwen-plus", ModelProvider.QWEN.getDefaultModel());
        assertEquals("gpt-4o-mini", ModelProvider.CUSTOM.getDefaultModel());
    }

    @Test
    public void providerProfilesHaveDistinctIds() {
        assertNotEquals(ModelProvider.DEEPSEEK.getId(), ModelProvider.QWEN.getId());
        assertNotEquals(ModelProvider.QWEN.getId(), ModelProvider.CUSTOM.getId());
    }

    @Test
    public void unknownProviderFallsBackToDeepSeek() {
        assertEquals(ModelProvider.DEEPSEEK, ModelProvider.fromId("not-a-provider"));
        assertEquals(0, ModelProvider.indexOf("not-a-provider"));
    }
}
