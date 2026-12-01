package com.xiaoman.ledger.agent;

/** Dependencies injected into tools; keeps tools independent of Android. */
public final class AgentContext {
    private final LedgerStore store;
    private final GatewayClient gateway;
    private final boolean gatewayEnabled;
    private final String locale;
    private final CategoryRules rules;
    private final String clientVersion;

    public AgentContext(LedgerStore store, GatewayClient gateway, boolean gatewayEnabled,
                        String locale, String clientVersion) {
        this.store = store;
        this.gateway = gateway;
        this.gatewayEnabled = gatewayEnabled;
        this.locale = locale == null ? "zh-CN" : locale;
        this.clientVersion = clientVersion == null ? GatewayContract.CLIENT_VERSION : clientVersion;
        this.rules = new CategoryRules(store);
    }

    public LedgerStore getStore() { return store; }
    public GatewayClient getGateway() { return gateway; }
    public boolean isGatewayEnabled() { return gatewayEnabled; }
    public String getLocale() { return locale; }
    public String getClientVersion() { return clientVersion; }
    public CategoryRules getRules() { return rules; }
}
