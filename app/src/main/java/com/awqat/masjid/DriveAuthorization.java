package com.awqat.masjid;

import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;

import java.util.function.Consumer;

interface DriveAuthorization {
    void request(Consumer<Result> callback);
    Result resolve(Intent data);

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

        Result(String token, IntentSender consent) {
            this.token = token;
            this.consent = consent;
        }
    }
}
