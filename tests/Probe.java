package org.moi.cafebazaarbilling;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.view.View;
import androidx.activity.result.ActivityResultCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.ActivityResultRegistry;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import ir.cafebazaar.poolakey.entity.PurchaseInfo;
import ir.cafebazaar.poolakey.entity.PurchaseState;
import org.moi.scheme.MoiView;

/** Test-only replacement for the sample's provider, never shipped in the library ZIP. */
public final class Probe implements MoiView {
    private Channel channel;
    private Checkout checkout;
    private Activity activity;
    private boolean started;

    private static boolean accepted(String app, String sku, String token, String payload,
                                    PurchaseState state, String expected) {
        PurchaseInfo item = new PurchaseInfo("order", token, payload, app, state, 0,
            sku, "{}", "fixture");
        return BazaarBilling.matches(item, "org.example", "sku", expected);
    }

    private static boolean receipts() {
        PurchaseState ok = PurchaseState.PURCHASED;
        return accepted("org.example", "sku", "token", "new", ok, "new")
            && accepted("org.example", "sku", "token", "old", ok, null)
            && !accepted("org.example", "sku", "token", "old", ok, "new")
            && !accepted("org.example", "other", "token", "new", ok, "new")
            && !accepted("org.other", "sku", "token", "new", ok, null)
            && !accepted("org.example", "sku", " ", "new", ok, "new")
            && !accepted("org.example", "sku", "token", "new", PurchaseState.REFUNDED, null);
    }

    @Override public View mount(Activity owner, Channel sink) {
        activity = owner;
        channel = sink;
        sink.ready(false);
        return new View(owner);
    }
    @Override public void update(String settings, boolean rtl) {}
    @Override public void resume() {
        if (started) return;
        started = true;
        if (!receipts()) channel.emit("FAIL-receipts", "");
        else channel.onUi(() -> launch(false));
    }

    private void launch(boolean sender) {
        checkout = new Checkout();
        ActivityResultRegistry registry = checkout.attach(activity, () -> channel.emit("FAIL-launch", ""));
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("text/plain");
        ActivityResultCallback<androidx.activity.result.ActivityResult> result = event -> {
            checkout.detach();
            if (event.getResultCode() != Activity.RESULT_CANCELED) channel.emit("FAIL-result", "");
            else if (sender) channel.emit("PASS-probe", "");
            else channel.onUi(() -> launch(true));
        };
        // Poolakey registers both contracts under the same key.
        ActivityResultLauncher<Intent> direct = registry.register("payment", new ActivityResultContracts.StartActivityForResult(), result);
        ActivityResultLauncher<IntentSenderRequest> indirect = registry.register("payment", new ActivityResultContracts.StartIntentSenderForResult(), result);
        if (sender) {
            PendingIntent pending = PendingIntent.getActivity(activity, 0, picker, PendingIntent.FLAG_IMMUTABLE);
            indirect.launch(new IntentSenderRequest.Builder(pending).build());
        } else direct.launch(picker);
    }

    @Override public void close() {
        if (checkout != null) checkout.detach();
        activity = null;
    }
}
