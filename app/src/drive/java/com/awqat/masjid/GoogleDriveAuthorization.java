package com.awqat.masjid;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import com.google.android.gms.auth.api.identity.AuthorizationClient;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;

import java.util.Collections;
import java.util.function.Consumer;

public final class GoogleDriveAuthorization implements DriveAuthorization {
    private static final Scope APP_DATA = new Scope("https://www.googleapis.com/auth/drive.appdata");
    private final AuthorizationClient client;

    public GoogleDriveAuthorization(Context context) {
        client = Identity.getAuthorizationClient(context);
    }

    @Override public void request(Consumer<Result> callback) {
        AuthorizationRequest request = AuthorizationRequest.builder()
                .setRequestedScopes(Collections.singletonList(APP_DATA)).build();
        client.authorize(request).addOnSuccessListener(result -> callback.accept(adapt(result)))
                .addOnFailureListener(failure -> callback.accept(null));
    }

    @Override public Result resolve(Intent data) {
        try {
            return adapt(client.getAuthorizationResultFromIntent(data));
        } catch (ApiException | RuntimeException rejected) {
            return null;
        }
    }

    private static Result adapt(AuthorizationResult result) {
        PendingIntent pending = result.getPendingIntent();
        if (result.hasResolution()) return pending == null ? null : new Result(null, pending.getIntentSender());
        String token = result.getAccessToken();
        if (token == null || token.isEmpty() || !result.getGrantedScopes().contains(APP_DATA.getScopeUri())) return null;
        return new Result(token, null);
    }
}
