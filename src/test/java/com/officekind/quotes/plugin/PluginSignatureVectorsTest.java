package com.officekind.quotes.plugin;

import com.adventsys.platform.plugincall.PluginSignatureV2;
import com.adventsys.platform.plugincall.PluginSigningVectors;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * This service signs what platform-service verifies (openspec: add-plugin-registry, task 4.4).
 *
 * <p>The vectors ship inside platform-core, so both sides of the contract assert against one file
 * rather than against each other's code. That is the lesson from v1: two implementations of a
 * canonical string drifted, and the symptom was a 401 indistinguishable from a wrong secret.
 *
 * <p>This service does not reimplement the scheme — it calls {@code PluginSignatureV2}. So this
 * test is really checking that the library on this classpath is the one the verifier uses, which is
 * what a version bump could quietly change.
 */
class PluginSignatureVectorsTest {

    @Test
    void everyVectorSignsToTheRecordedSignature() {
        assertThat(PluginSigningVectors.all()).isNotEmpty();
        for (PluginSigningVectors.Vector v : PluginSigningVectors.all()) {
            byte[] body = v.body() == null ? new byte[0] : v.body().getBytes(StandardCharsets.UTF_8);

            assertThat(PluginSignatureV2.sha256Hex(body))
                    .as("body hash for vector '%s'", v.name())
                    .isEqualTo(v.bodySha256());

            assertThat(PluginSignatureV2.canonical(v.timestamp(), v.tenantId(), v.pluginId(),
                            v.method(), v.path(), v.bodySha256()))
                    .as("canonical string for vector '%s'", v.name())
                    .isEqualTo(v.canonical());

            assertThat(PluginSignatureV2.sign(PluginSigningVectors.secret(), v.timestamp(),
                            v.tenantId(), v.pluginId(), v.method(), v.path(), body))
                    .as("signature for vector '%s'", v.name())
                    .isEqualTo(v.signature());
        }
    }

    /** An empty body and no body must agree, or a future GET would sign differently from a POST. */
    @Test
    void anEmptyBodyHashesLikeNoBody() {
        assertThat(PluginSignatureV2.sha256Hex(new byte[0]))
                .isEqualTo(PluginSignatureV2.sha256Hex(null));
    }
}
