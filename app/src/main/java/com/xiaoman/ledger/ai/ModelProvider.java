package com.xiaoman.ledger.ai;

/** Built-in OpenAI-compatible model providers supported by the personal-use client. */
public enum ModelProvider {
    DEEPSEEK("deepseek", "DeepSeek", "https://api.deepseek.com", "deepseek-flash"),
    QWEN("qwen", "通义千问", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
    CUSTOM("custom", "自定义 OpenAI 兼容接口", "https://api.openai.com/v1", "gpt-4o-mini"),
    /** Local Mastra agent service for development; default base URL targets the Android emulator host. */
    MASTRA("mastra", "Mastra 智能体服务（开发）", "http://10.0.2.2:4111", "xiaomanAgent");

    private final String id;
    private final String displayName;
    private final String defaultBaseUrl;
    private final String defaultModel;

    ModelProvider(String id, String displayName, String defaultBaseUrl, String defaultModel) {
        this.id = id;
        this.displayName = displayName;
        this.defaultBaseUrl = defaultBaseUrl;
        this.defaultModel = defaultModel;
    }

    public String getId() { return id; }
    public String getDisplayName() { return displayName; }
    public String getDefaultBaseUrl() { return defaultBaseUrl; }
    public String getDefaultModel() { return defaultModel; }

    public static ModelProvider fromId(String id) {
        if (id != null) {
            for (ModelProvider provider : values()) {
                if (provider.id.equals(id)) return provider;
            }
        }
        return DEEPSEEK;
    }

    public static int indexOf(String id) {
        ModelProvider target = fromId(id);
        ModelProvider[] providers = values();
        for (int i = 0; i < providers.length; i++) {
            if (providers[i] == target) return i;
        }
        return 0;
    }

    public static String[] displayNames() {
        ModelProvider[] providers = values();
        String[] names = new String[providers.length];
        for (int i = 0; i < providers.length; i++) names[i] = providers[i].displayName;
        return names;
    }
}
