package dev.dp.platform.runtime;

import java.util.UUID;

/** Stable identifiers shared by runtime-node bootstrap, fallback placement and tests. */
public final class RuntimeNodes {

    public static final UUID DEFAULT_NODE_ID = UUID.fromString("00000000-0000-0000-0000-000000000020");
    public static final String DEFAULT_NODE_NAME = "local";

    private RuntimeNodes() {
    }
}
