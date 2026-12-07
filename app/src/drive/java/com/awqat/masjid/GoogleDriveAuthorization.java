package com.awqat.masjid;

import android.accounts.Account;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import com.google.android.gms.auth.api.identity.AuthorizationClient;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.ClearTokenRequest;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.CommonStatusCodes;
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
        request("", callback);
    }

    @Override public void request(String email, Consumer<Result> callback) {
        var request = AuthorizationRequest.builder().setRequestedScopes(Collections.singletonList(APP_DATA));
        if (!email.isEmpty()) request.setAccount(new Account(email, "com.google"));
        client.authorize(request.build()).addOnSuccessListener(result -> callback.accept(adapt(result)))
                .addOnFailureListener(failure -> callback.accept(failure(failure)));
    }

    @Override public Result resolve(Intent data) {
        try {
            return adapt(client.getAuthorizationResultFromIntent(data));
        } catch (ApiException | RuntimeException rejected) {
            return failure(rejected);
        }
    }

    @Override public void invalidate(String token, Runnable finished) {
        client.clearToken(ClearTokenRequest.builder().setToken(token).build())
                .addOnCompleteListener(ignored -> finished.run());
    }

    private static Result adapt(AuthorizationResult result) {
        PendingIntent pending = result.getPendingIntent();
        if (result.hasResolution()) return pending == null ? null : new Result(null, pending.getIntentSender());
        String token = result.getAccessToken();
        if (token == null || token.isEmpty() || !result.getGrantedScopes().contains(APP_DATA.getScopeUri())) return null;
        return new Result(token, null);
    }

    private static Result failure(Exception failure) {
        int status = failure instanceof ApiException api ? api.getStatusCode() : CommonStatusCodes.ERROR;
        int text = switch (status) {
            case CommonStatusCodes.DEVELOPER_ERROR -> R.string.backup_drive_configuration;
            case CommonStatusCodes.NETWORK_ERROR -> R.string.backup_drive_network;
            case CommonStatusCodes.CANCELED -> R.string.backup_consent_incomplete;
            default -> R.string.backup_access_required;
        };
        return new Result(null, null, text);
    }
}
