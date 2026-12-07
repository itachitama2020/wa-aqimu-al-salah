package com.awqat.masjid;

import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;

import java.util.function.Consumer;

interface DriveAuthorization {
    void request(Consumer<Result> callback);
    default void request(String email, Consumer<Result> callback) { request(callback); }
    Result resolve(Intent data);
    default void invalidate(String token, Runnable finished) { finished.run(); }

    static DriveAuthorization create(Context context) {
        try {
            return Class.forName("com.awqat.masjid.GoogleDriveAuthorization")
                    .asSubclass(DriveAuthorization.class).getConstructor(Context.class).newInstance(context);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    final class Result {
        final String token;
        final IntentSender consent;
        final int message;

        Result(String token, IntentSender consent) {
            this(token, consent, 0);
        }

        Result(String token, IntentSender consent, int message) {
            this.token = token;
            this.consent = consent;
            this.message = message;
        }
    }
}
