package com.fileark.core.orchestrator;

/** 扫描编排事件回调。 */
public interface ScanEventListener {

    ScanEventListener NOOP = new ScanEventListener() {
    };

    default void onPhase(String phase) {
    }

    default void onProgress(long count, String current) {
    }

    default void onSuspectedGroups(int total) {
    }

    default void onGroupConfirmed(int index, int total, int members) {
    }

    default boolean cancelled() {
        return false;
    }
}
