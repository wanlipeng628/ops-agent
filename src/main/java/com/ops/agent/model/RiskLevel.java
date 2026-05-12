package com.ops.agent.model;

/**
 * 风险等级
 */
public enum RiskLevel {
    SAFE("安全", "\u001B[32m"),       // 绿色
    WARNING("警告", "\u001B[33m"),    // 黄色
    DANGEROUS("危险", "\u001B[31m");  // 红色

    private final String label;
    private final String color;

    RiskLevel(String label, String color) {
        this.label = label;
        this.color = color;
    }

    public String getLabel() { return label; }
    public String getColor() { return color; }
}
