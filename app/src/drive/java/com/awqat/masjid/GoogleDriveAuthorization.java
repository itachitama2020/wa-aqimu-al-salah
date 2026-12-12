package com.awqat.masjid;

import android.accounts.Account;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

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
    private static final Scope APP_DATA = new Scope(APP_DATA_SCOPE);
    private final AuthorizationClient client;

    public GoogleDriveAuthorization(Context context) {
        client = Identity.getAuthorizationClient(context);
    }

    @Override public void request(Consumer<Result> callback) {
        request("", callback);
    }

    @Override public void request(String email, Consumer<Result> callback) {
        request(email, false, callback);
    }

    @Override public void request(String email, boolean chooseAccount, Consumer<Result> callback) {
        var request = AuthorizationRequest.builder().setRequestedScopes(Collections.singletonList(APP_DATA));
        if (!email.isEmpty()) request.setAccount(new Account(email, "com.google"));
        if (chooseAccount) request.setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT);
        client.authorize(request.build()).addOnSuccessListener(result -> callback.accept(adapt(result)))
                .addOnFailureListener(failure -> callback.accept(failure(failure, "authorize")));
    }

    @Override public Result resolve(Intent data) {
        try {
            return adapt(client.getAuthorizationResultFromIntent(data));
        } catch (ApiException | RuntimeException rejected) {
            return failure(rejected, "consent");
        }
    }

    @Override public void invalidate(String token, Runnable finished) {
        client.clearToken(ClearTokenRequest.builder().setToken(token).build())
                .addOnCompleteListener(ignored -> finished.run());
    }

    private static Result adapt(AuthorizationResult result) {
        PendingIntent pending = result.getPendingIntent();
        if (pending != null) return new Result(null, pending.getIntentSender());
        String token = result.getAccessToken();
        if (token == null || token.isEmpty()) return new Result(null, null, R.string.backup_consent_incomplete);
        if (!DriveAuthorization.grantsAppData(result.getGrantedScopes())) {
            Log.w("DriveAuthorization", "Google did not grant the Drive application scope");
            return new Result(null, null, R.string.backup_drive_scope_required);
        }
        return new Result(token, null);
    }

    private static Result failure(Exception failure, String stage) {
        int status = failure instanceof ApiException api ? api.getStatusCode() : CommonStatusCodes.ERROR;
        Log.w("DriveAuthorization", stage + " failed with Google status " + status);
        // A generic INTERNAL_ERROR can also mean a temporary outage. Only classify an
        // explicit registration denial as configuration and never log the raw response.
        if (failure instanceof ApiException api && DriveAuthorization.registrationRejected(api.getStatusMessage())) {
            return new Result(null, null, R.string.backup_drive_configuration);
        }
        int text = switch (status) {
            case CommonStatusCodes.DEVELOPER_ERROR -> R.string.backup_drive_configuration;
            case CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> R.string.backup_drive_network;
            case CommonStatusCodes.CANCELED, CommonStatusCodes.RESOLUTION_REQUIRED -> R.string.backup_consent_incomplete;
            case CommonStatusCodes.SIGN_IN_REQUIRED, CommonStatusCodes.INVALID_ACCOUNT -> R.string.backup_drive_account_required;
            case CommonStatusCodes.API_NOT_CONNECTED, CommonStatusCodes.INTERNAL_ERROR -> R.string.backup_drive_services;
            default -> R.string.backup_drive_authorization_failed;
        };
        return new Result(null, null, text);
    }
}
