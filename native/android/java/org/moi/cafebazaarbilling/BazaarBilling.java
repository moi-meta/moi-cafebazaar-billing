package org.moi.cafebazaarbilling;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import ir.cafebazaar.poolakey.Connection;
import ir.cafebazaar.poolakey.Payment;
import ir.cafebazaar.poolakey.config.PaymentConfiguration;
import ir.cafebazaar.poolakey.config.SecurityCheck;
import ir.cafebazaar.poolakey.entity.PurchaseInfo;
import ir.cafebazaar.poolakey.entity.PurchaseState;
import ir.cafebazaar.poolakey.entity.SkuDetails;
import ir.cafebazaar.poolakey.request.PurchaseRequest;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.spec.X509EncodedKeySpec;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import kotlin.Unit;
import org.json.JSONException;
import org.json.JSONObject;
import org.moi.scheme.MoiService;

/** One signed, non-consumable in-app product. The caller owns entitlement storage. */
public final class BazaarBilling implements MoiService {
    private enum Phase { IDLE, CONNECT, INVENTORY, PRICE, CHECKOUT }
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> fail("store-timeout");
    private Activity activity;
    private Channel channel;
    private Payment payment;
    private Connection connection;
    private Checkout checkout;
    private Phase phase = Phase.IDLE;
    private String sku, publicKey;
    private long serial, operation;
    private boolean resumed, available, refreshOnFinish;

    @Override public void attach(Activity owner, Channel sink) {
        activity = owner;
        channel = sink;
    }

    private void emit(String event, String value) {
        if (activity != null && !channel.emit(event, value))
            channel.emit("error", "delivery-failed");
    }

    @Override public void update(String settings, boolean rtl) {
        try {
            JSONObject data = new JSONObject(settings);
            String product = data.getString("product");
            String key = data.getString("publicKey");
            long next = data.getLong("serial");
            String action = data.getString("action");
            if (sku == null) {
                if (product.trim().isEmpty() || key.trim().isEmpty()) {
                    emit("error", "missing-configuration");
                    return;
                }
                KeyFactory.getInstance("RSA").generatePublic(
                    new X509EncodedKeySpec(Base64.decode(key, Base64.DEFAULT)));
                sku = product;
                publicKey = key;
                // Restoring a model can restore its last command. Never replay it.
                serial = next;
                if (resumed) sync();
                return;
            }
            if (!sku.equals(product) || !publicKey.equals(key)) {
                emit("error", "change-session-key");
                return;
            }
            if (next <= serial) return;
            serial = next;
            if (!resumed || phase != Phase.IDLE) {
                emit("error", "busy");
                return;
            }
            switch (action) {
                case "refresh": sync(); break;
                case "buy":
                    String reference = data.has("payload") ? data.getString("payload") : "";
                    if (!reference.isEmpty() && !reference.matches("[A-Za-z0-9_-]{16,128}")) {
                        emit("error", "invalid-payload");
                        break;
                    }
                    if (available) buy(reference);
                    else emit("error", "not-available");
                    break;
                default: emit("error", "invalid-command");
            }
        } catch (JSONException e) {
            emit("error", "invalid-settings");
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            emit("error", "invalid-public-key");
        }
    }

    @Override public void resume() {
        resumed = true;
        if (sku != null) sync();
    }
    @Override public void pause() {
        resumed = false;
        // The user can spend an arbitrary amount of time in Bazaar.
        if (phase == Phase.CHECKOUT) ui.removeCallbacks(timeout);
    }

    private long begin(Phase next) {
        available = false;
        phase = next;
        ui.removeCallbacks(timeout);
        ui.postDelayed(timeout, 30000);
        return ++operation;
    }

    // Poolakey can report connection failure synchronously from connect().
    // Always post, and discard callbacks from retired operations or mounts.
    private Unit post(long id, Runnable work) {
        channel.onUi(() -> {
            if (activity != null && operation == id) {
                try { work.run(); }
                catch (RuntimeException e) { fail("store-unavailable"); }
            }
        });
        return Unit.INSTANCE;
    }

    private void sync() {
        if (phase != Phase.IDLE) {
            refreshOnFinish = true;
            if (phase == Phase.CHECKOUT) {
                ui.removeCallbacks(timeout);
                ui.postDelayed(timeout, 30000);
            }
            return;
        }
        refreshOnFinish = false;
        try {
            if (connection != null) {
                inventory();
                return;
            }
            long id = begin(Phase.CONNECT);
            Payment client = new Payment(activity,
                new PaymentConfiguration(new SecurityCheck.Enable(publicKey), false));
            payment = client;
            connection = client.connect(callback -> {
                callback.connectionSucceed(() -> post(id, this::inventory));
                callback.connectionFailed(error -> disconnected(client));
                callback.disconnected(() -> disconnected(client));
                return Unit.INSTANCE;
            });
        } catch (RuntimeException e) {
            fail("store-unavailable");
        }
    }

    private Unit disconnected(Payment client) {
        channel.onUi(() -> {
            if (payment == client) fail("store-unavailable");
        });
        return Unit.INSTANCE;
    }

    private void inventory() {
        long id = begin(Phase.INVENTORY);
        payment.getPurchasedProducts(callback -> {
            callback.querySucceed(items -> post(id, () -> inventoryResult(items)));
            callback.queryFailed(error -> post(id, () -> fail("inventory-failed")));
            return Unit.INSTANCE;
        });
    }

    private void inventoryResult(List<PurchaseInfo> items) {
        for (PurchaseInfo item : items) {
            if (sku.equals(item.getProductId()) && item.getPurchaseState() == PurchaseState.PURCHASED) {
                receipt(item, null);
                return;
            }
        }
        emit("unowned", sku);
        long id = begin(Phase.PRICE);
        payment.getInAppSkuDetails(Collections.singletonList(sku), callback -> {
            callback.getSkuDetailsSucceed(offers -> post(id, () -> {
                for (SkuDetails offer : offers) {
                    if (sku.equals(offer.getSku()) && !offer.getPrice().trim().isEmpty()) {
                        available = true;
                        emit("available", offer.getPrice());
                        finish();
                        return;
                    }
                }
                fail("product-unavailable");
            }));
            callback.getSkuDetailsFailed(error -> post(id, () -> fail("price-failed")));
            return Unit.INSTANCE;
        });
    }

    private void buy(String reference) {
        long id = begin(Phase.CHECKOUT);
        String nonce = reference.isEmpty() ? UUID.randomUUID().toString() : reference;
        try {
            checkout = new Checkout();
            payment.purchaseProduct(
                checkout.attach(activity, () -> post(id, () -> fail("launch-failed"))),
                new PurchaseRequest(sku, nonce, null), callback -> {
                    callback.purchaseSucceed(item -> post(id, () -> receipt(item, nonce)));
                    callback.purchaseCanceled(() -> post(id, () -> {
                        emit("cancelled", sku);
                        refreshOnFinish = true;
                        finish();
                    }));
                    callback.purchaseFailed(error -> post(id, () -> fail("checkout-failed")));
                    callback.failedToBeginFlow(error -> post(id, () -> fail("launch-failed")));
                    return Unit.INSTANCE;
                });
        } catch (RuntimeException e) {
            fail("launch-failed");
        }
    }

    // SecurityCheck.Enable verifies signatures for both checkout and restore.
    static boolean matches(PurchaseInfo item, String app, String product, String nonce) {
        return item != null && item.getPurchaseState() == PurchaseState.PURCHASED
            && app.equals(item.getPackageName()) && product.equals(item.getProductId())
            && !item.getPurchaseToken().trim().isEmpty()
            && (nonce == null || nonce.equals(item.getPayload()));
    }

    private void receipt(PurchaseInfo item, String nonce) {
        if (!matches(item, activity.getPackageName(), sku, nonce)) {
            fail("invalid-receipt");
            return;
        }
        emit("owned", item.getPurchaseToken());
        finish();
    }

    private void finish() {
        ++operation;
        ui.removeCallbacks(timeout);
        if (checkout != null) {
            checkout.detach();
            checkout = null;
        }
        phase = Phase.IDLE;
        if (resumed && refreshOnFinish) sync();
    }

    private void disconnect() {
        available = false;
        Connection old = connection;
        connection = null;
        payment = null;
        if (old != null) {
            try { old.disconnect(); }
            catch (RuntimeException ignored) { /* Already disconnected by the OS. */ }
        }
    }

    private void fail(String reason) {
        disconnect();
        emit("error", reason);
        finish();
    }

    @Override public void close() {
        resumed = false;
        activity = null;
        publicKey = null;
        disconnect();
        finish();
    }
}
