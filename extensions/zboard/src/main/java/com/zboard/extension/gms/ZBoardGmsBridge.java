package com.zboard.extension.gms;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;

/**
 * Pure-Android helper that checks whether the optional Z-Board MicroG RE Support patch
 * is enabled, verifies that Morphe GmsCore / microG RE is installed and has a Google account
 * signed in, and builds an Intent to open its sign-in screen.
 */
public final class ZBoardGmsBridge {
    public static final String META_GMS_CORE_PACKAGE = "com.zboard.extension.GMS_CORE_PACKAGE";
    private static final String GOOGLE_ACCOUNT_TYPE = "com.google";

    public enum Status {
        PATCH_DISABLED,
        GMS_NOT_INSTALLED,
        NEEDS_SIGN_IN,
        CONNECTED
    }

    private ZBoardGmsBridge() {
    }

    public static String getGmsCorePackage(Context context) {
        if (context == null) return "";
        try {
            ApplicationInfo ai = context.getPackageManager()
                    .getApplicationInfo(context.getPackageName(), PackageManager.GET_META_DATA);
            Bundle meta = ai != null ? ai.metaData : null;
            if (meta == null) return "";
            String pkg = meta.getString(META_GMS_CORE_PACKAGE, "");
            return pkg != null ? pkg.trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static boolean isPatchEnabled(Context context) {
        return !getGmsCorePackage(context).isEmpty();
    }

    public static Status getStatus(Context context) {
        String gmsPkg = getGmsCorePackage(context);
        if (gmsPkg.isEmpty()) {
            return Status.PATCH_DISABLED;
        }
        if (!isPackageInstalled(context, gmsPkg)) {
            return Status.GMS_NOT_INSTALLED;
        }
        try {
            AccountManager am = AccountManager.get(context);
            if (am != null) {
                Account[] accounts = am.getAccountsByType(GOOGLE_ACCOUNT_TYPE);
                if (accounts != null && accounts.length > 0) {
                    return Status.CONNECTED;
                }
            }
        } catch (SecurityException ignored) {
            // GET_ACCOUNTS not granted; fall back to checking if GmsCore is reachable.
            return Status.NEEDS_SIGN_IN;
        } catch (Throwable ignored) {
            return Status.NEEDS_SIGN_IN;
        }
        return Status.NEEDS_SIGN_IN;
    }

    public static Intent buildOpenGmsIntent(Context context) {
        String gmsPkg = getGmsCorePackage(context);
        if (!gmsPkg.isEmpty()) {
            try {
                Intent launch = context.getPackageManager().getLaunchIntentForPackage(gmsPkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    return launch;
                }
            } catch (Throwable ignored) {
            }
        }
        Intent fallback = new Intent(Settings.ACTION_ADD_ACCOUNT);
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return fallback;
    }

    private static boolean isPackageInstalled(Context context, String pkg) {
        try {
            context.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
