package com.mdroid.ai;

import org.json.JSONObject;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Locale;

import javax.net.ssl.SSLException;

/**
 * Clean English provider errors for chat. Raw provider JSON
 * (which may be in any language) goes to the Error Log only,
 * never into a chat bubble.
 */
final class ProviderErrors {
    private ProviderErrors() { }

    /** Exception carrying an already-clean English message. */
    static class Clean extends Exception {
        final int status;
        Clean(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /** Log the raw body, return a clean English message. */
    static String cleanHttp(int status, String rawBody) {
        String raw = rawBody == null ? "" : rawBody;
        LogBuffer.log("error", "Provider HTTP " + status,
                raw.length() > 800 ? raw.substring(0, 800) : raw);
        String type = "";
        String code = "";
        try {
            JSONObject root = new JSONObject(raw);
            JSONObject err = root.optJSONObject("error");
            if (err != null) {
                type = err.optString("type", "")
                        .toLowerCase(Locale.ROOT);
                code = err.optString("code", "")
                        .toLowerCase(Locale.ROOT);
            }
        } catch (Exception ignored) { }
        String both = type + " " + code + " "
                + raw.toLowerCase(Locale.ROOT);
        if (both.contains("model_unavailable")
                || both.contains("model unavailable")
                || both.contains("overloaded")
                || status == 503) {
            return "Model is busy right now. Try again in a "
                    + "moment, or pick another model in "
                    + "Settings, AI Provider.";
        }
        if (status == 429 || both.contains("rate_limit")
                || both.contains("rate limit")
                || both.contains("too many requests")) {
            return "Too many requests right now. Wait a "
                    + "moment, then try again.";
        }
        if (status == 401 || status == 403
                || both.contains("invalid_api_key")
                || both.contains("unauthorized")
                || both.contains("authentication")) {
            return "The provider rejected the API key. "
                    + "Check the key in Settings, AI Provider.";
        }
        if (status == 404 || both.contains("model_not_found")
                || both.contains("no such model")) {
            return "Model not found at this provider. Check "
                    + "the model name in Settings, AI Provider.";
        }
        if (both.contains("image_url")
                || both.contains("vision")
                || both.contains("multimodal")
                || both.contains("image input")
                || both.contains("does not support image")
                || both.contains("cannot read image")) {
            return "This model cannot read images. Pick a "
                    + "vision model in Settings, AI Provider, "
                    + "or send text only, then try again.";
        }
        if (status == 400 && (both.contains("context")
                || both.contains("too long")
                || both.contains("max_tokens"))) {
            return "This chat is too long for the model. "
                    + "Start a new chat and try again.";
        }
        if (status == 400 || status == 422) {
            return "The provider rejected this request. "
                    + "Check the model name, or try a new chat.";
        }
        if (status == 402 || both.contains("quota")
                || both.contains("insufficient")
                || both.contains("balance")) {
            return "Provider quota or balance is used up. "
                    + "Top up, or pick another provider/model.";
        }
        if (status == 408 || status == 504) {
            return "The provider took too long to reply. "
                    + "Try again.";
        }
        if (status >= 500) {
            return "The provider server had a problem "
                    + "(HTTP " + status + "). Try again in a "
                    + "moment, or pick another model.";
        }
        return "Provider error (HTTP " + status + "). "
                + "Check Settings, AI Provider, then try again.";
    }

    /** Clean English for non-HTTP failures (network etc.). */
    static String cleanException(Exception e) {
        if (e instanceof Clean) return e.getMessage();
        LogBuffer.log("error", "Provider failure: " + e);
        if (e instanceof SocketTimeoutException) {
            return "The provider took too long to reply. "
                    + "Try again.";
        }
        if (e instanceof UnknownHostException) {
            return "Cannot reach the provider. Check your "
                    + "internet and the base URL in Settings, "
                    + "AI Provider.";
        }
        if (e instanceof ConnectException) {
            return "Cannot connect to the provider. Check "
                    + "your internet and the base URL.";
        }
        if (e instanceof SSLException) {
            return "Secure connection to the provider failed. "
                    + "Check the base URL starts with https://.";
        }
        String m = e.getMessage() == null ? "" : e.getMessage();
        // Never leak raw JSON or stack-style text into chat.
        if (m.contains("{") || m.length() > 160) {
            return "Something went wrong talking to the "
                    + "provider. Details are in the Error Log.";
        }
        return m.isEmpty()
                ? "Something went wrong. Try again." : m;
    }
}
