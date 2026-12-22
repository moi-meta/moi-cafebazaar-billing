package org.moi.cafebazaarbilling;

import android.app.Activity;
import android.app.Fragment;
import android.content.Intent;
import android.content.IntentSender;
import androidx.activity.result.ActivityResultRegistry;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContract;
import androidx.core.app.ActivityOptionsCompat;

/**
 * Poolakey uses AndroidX contracts. On an SDL Activity a platform fragment can
 * receive its own results without intercepting the host's document/share codes.
 */
@SuppressWarnings("deprecation")
public final class Checkout extends Fragment {
    private static final int CHECKOUT = 1;
    private Runnable failure;
    private int request;
    private ActivityResultRegistry registry;

    // Required for Android to recreate a fragment after process death.
    public Checkout() {}

    ActivityResultRegistry attach(Activity activity, Runnable failed) {
        failure = failed;
        registry = new ActivityResultRegistry() {
            @Override public <I, O> void onLaunch(int code, ActivityResultContract<I, O> contract,
                                                   I input, ActivityOptionsCompat options) {
                if (registry != this) return;
                request = code;
                try {
                    if (input instanceof IntentSenderRequest) {
                        IntentSenderRequest sender = (IntentSenderRequest) input;
                        startIntentSenderForResult(sender.getIntentSender(), CHECKOUT,
                            sender.getFillInIntent(), sender.getFlagsMask(), sender.getFlagsValues(), 0, null);
                    } else if (input instanceof Intent) {
                        startActivityForResult((Intent) input, CHECKOUT);
                    } else {
                        failure.run();
                    }
                } catch (IntentSender.SendIntentException | RuntimeException e) {
                    failure.run();
                }
            }
        };
        activity.getFragmentManager().beginTransaction().add(this, null).commitNow();
        return registry;
    }

    @Override public void onActivityResult(int code, int result, Intent data) {
        if (code != CHECKOUT || registry == null) return;
        try {
            if (!registry.dispatchResult(request, result, data)) failure.run();
        } catch (RuntimeException e) {
            failure.run();
        }
    }

    @Override public void onResume() {
        super.onResume();
        // An orphaned result cannot authorize a purchase. The new session
        // queries signed inventory instead of replaying the old request.
        if (registry == null) detach();
    }

    void detach() {
        registry = null;
        failure = null;
        if (isAdded() && !isRemoving() && !getFragmentManager().isDestroyed())
            getFragmentManager().beginTransaction().remove(this).commitAllowingStateLoss();
    }
}
