package com.fileark.core.plan;

/** 计划状态。 */
public enum PlanStatus {
    PLANNED, EXECUTING, EXECUTED, FAILED, ROLLED_BACK, NEEDS_REVIEW, ACKNOWLEDGED
}
