package com.blockendcall.android.service;

import android.telecom.Call;
import android.telecom.CallScreeningService;
import android.net.Uri;
import android.util.Log;

import com.blockendcall.android.api.ApiClient;
import com.blockendcall.android.api.BlockedNumberApi;
import com.blockendcall.android.model.ApiResponse;
import com.blockendcall.android.model.NumberCheckResult;
import com.blockendcall.android.util.NotificationHelper;
import com.blockendcall.android.util.SessionManager;

import retrofit2.Response;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Intercepts incoming calls and silently rejects numbers confirmed as spam by the community.
 * Must be set as the default Call Screening app via system settings (RoleManager.ROLE_CALL_SCREENING).
 */
public class BlockCallScreeningService extends CallScreeningService {

    private static final String TAG = "BlockCallScreening";
    private static final ThreadPoolExecutor CHECK_EXECUTOR = new ThreadPoolExecutor(
            2, 2, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(16),
            task -> {
                Thread thread = new Thread(task, "blockendcall-call-check");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.AbortPolicy());

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationHelper.createChannels(this);
    }

    @Override
    public void onScreenCall(Call.Details callDetails) {
        if (callDetails == null) return;
        Uri handle = callDetails.getHandle();
        String incomingNumber = handle == null ? null : handle.getSchemeSpecificPart();
        if (incomingNumber == null || incomingNumber.isBlank()) {
            respondToCall(callDetails, buildAllowResponse());
            return;
        }

        try {
            CHECK_EXECUTOR.execute(() -> checkAndRespond(callDetails, incomingNumber));
        } catch (RejectedExecutionException overloaded) {
            Log.w(TAG, "Call check queue is full; allowing the call");
            respondToCall(callDetails, buildAllowResponse());
        }
    }

    private void checkAndRespond(Call.Details callDetails, String incomingNumber) {
        try {
            SessionManager session = new SessionManager(getApplicationContext());
            BlockedNumberApi api = ApiClient.getApi(session);

            retrofit2.Call<ApiResponse<NumberCheckResult>> checkCall = api.checkNumber(incomingNumber);
            checkCall.timeout().timeout(4, TimeUnit.SECONDS);
            Response<ApiResponse<NumberCheckResult>> response = checkCall.execute();

            if (response.isSuccessful() && response.body() != null && response.body().isSuccess()) {
                NumberCheckResult result = response.body().getData();
                if (result != null && result.isBlocked() && result.isConfirmed()) {
                    Log.i(TAG, "Blocking confirmed spam [" + result.getCategory()
                            + ", score=" + result.getSpamScore() + "]");
                    respondToCall(callDetails, buildRejectResponse());
                    NotificationHelper.notifyBlockedCall(
                            getApplicationContext(), incomingNumber, result.getCategory());
                    return;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Call check failed; allowing the call");
        }
        respondToCall(callDetails, buildAllowResponse());
    }

    private CallResponse buildRejectResponse() {
        return new CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSilenceCall(true)
                .setSkipCallLog(false)
                .setSkipNotification(false)
                .build();
    }

    private CallResponse buildAllowResponse() {
        return new CallResponse.Builder()
                .setDisallowCall(false)
                .setRejectCall(false)
                .build();
    }
}
