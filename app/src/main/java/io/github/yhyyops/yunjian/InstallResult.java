package io.github.yhyyops.yunjian;

import android.content.*;
import android.content.pm.PackageInstaller;

/** Explicit, non-exported callback. Never start an installer from the background. */
public final class InstallResult extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent result) {
        int id = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        if (id < 0 || !AndroidUpdate.action(context, id).equals(result.getAction())
                || id != AndroidUpdate.pending(context)) return;
        int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        UpdateActivity activity = UpdateActivity.find(id);
        if (activity != null) activity.result(status, result);
        else if (status != PackageInstaller.STATUS_SUCCESS) AndroidUpdate.abandon(context, id);
    }
}
