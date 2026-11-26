/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.knife.client.resource.pojo.model;

import com.pifu.knife.client.resource.pojo.model.BedrockModelPOJO;

public enum BedrockVersion {
    LEGACY("1.10.0"),
    NEW("1.12.0");

    private final String version;

    private BedrockVersion(String version) {
        this.version = version;
    }

    public String getVersion() {
        return this.version;
    }

    public static boolean isNewVersion(BedrockModelPOJO bedrockModel) {
        String[] checkVersion = bedrockModel.getFormatVersion().split("\\.", 3);
        String[] newVersion = NEW.getVersion().split("\\.", 3);
        if (checkVersion.length == 3 && newVersion.length == 3) {
            return Integer.parseInt(checkVersion[1]) >= Integer.parseInt(newVersion[1]);
        }
        return false;
    }

    public static boolean isLegacyVersion(BedrockModelPOJO bedrockModel) {
        return bedrockModel.getFormatVersion().equals(LEGACY.getVersion());
    }
}

