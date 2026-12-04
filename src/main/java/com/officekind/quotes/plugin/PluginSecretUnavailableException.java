package com.officekind.quotes.plugin;

/**
 * Platform could not be asked for this plugin's signing secret, or answered something unusable
 * (openspec: add-plugin-registry, task 4.4).
 *
 * <p>Deliberately not the same as "this tenant has not installed the plugin", which is an empty
 * answer rather than an exception: one means the hand-off will never work until someone installs
 * the plugin, the other means it may work on the next attempt. Collapsing them would make a
 * transient outage look like a permanent refusal to whoever reads the quote's hand-off status.
 */
public class PluginSecretUnavailableException extends RuntimeException {

    public PluginSecretUnavailableException(String message) {
        super(message);
    }

    public PluginSecretUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
