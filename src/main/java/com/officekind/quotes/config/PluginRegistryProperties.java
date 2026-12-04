package com.officekind.quotes.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Settings under {@code plugin.*} — how OK Quotes proves it is a registered plugin
 * (openspec: add-plugin-registry, task 4.4).
 *
 * <p>There is no "use v2" switch. Signing v2 means holding a per-tenant secret, and the only way to
 * hold one is to fetch it with these credentials: a flag could therefore only ever be wrong, and a
 * deployment with the credentials set but the flag off would sign v1 for no reason anybody could
 * see. {@link #isConfigured()} is the switch, and the startup line in
 * {@code PluginCallSigner} says which scheme the service will use.
 *
 * <p>Choosing the weaker scheme when unconfigured is not a downgrade: this is the <em>sender</em>.
 * Books decides what it accepts, and its {@code verify-mode} is what actually gates the call.
 */
@Component
@ConfigurationProperties(prefix = "plugin")
@Getter
@Setter
public class PluginRegistryProperties {

    /**
     * This plugin's id in the registry, which is part of what every call signs. Fixed rather than
     * derived from anything: the manifest declares it, and a mismatch is a refused call.
     */
    private String id = "ok-quotes";

    /** Where platform-service is, for fetching this plugin's per-tenant secrets. */
    private String platformUrl = "";

    /** Keycloak's token endpoint for the {@code ok-quotes-service} client credentials. */
    private String tokenUri = "";

    private String clientId = "ok-quotes-service";

    private String clientSecret = "";

    public boolean isConfigured() {
        return StringUtils.hasText(id) && StringUtils.hasText(platformUrl)
                && StringUtils.hasText(tokenUri) && StringUtils.hasText(clientSecret);
    }
}
