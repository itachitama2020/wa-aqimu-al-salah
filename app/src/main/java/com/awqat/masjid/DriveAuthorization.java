package com.awqat.masjid;

import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;

import java.util.Collection;
import java.util.function.Consumer;

interface DriveAuthorization {
    String APP_DATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata";

    static boolean grantsAppData(Collection<String> scopes) {
        return scopes != null && (scopes.contains(APP_DATA_SCOPE) || scopes.contains("https://www.googleapis.com/auth/drive.appfolder"));
    }

    static boolean registrationRejected(String message) {
        return message != null && (message.contains("UNREGISTERED_ON_API_CONSOLE")
                || message.contains("application is not registered to use OAuth"));
    }

    void request(Consumer<Result> callback);
    default void request(String email, Consumer<Result> callback) { request(callback); }
    default void request(String email, boolean chooseAccount, Consumer<Result> callback) { request(email, callback); }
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
