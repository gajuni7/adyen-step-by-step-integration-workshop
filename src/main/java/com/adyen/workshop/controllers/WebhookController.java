package com.adyen.workshop.controllers;

import java.security.SignatureException;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.adyen.model.notification.NotificationRequest;
import com.adyen.model.notification.NotificationRequestItem;
import com.adyen.util.HMACValidator;
import com.adyen.workshop.configurations.ApplicationConfiguration;

/**
 * REST controller for receiving Adyen webhook notifications
 */
@RestController
public class WebhookController {

    private static volatile String storedPaymentMethodId;
    private static volatile String pendingPreauthorisationReference;
    private static volatile String preauthorisationPspReference;
    private static volatile String lastPreauthorisationWebhookEvent = "None";
    private static volatile String lastPreauthorisationOperationResult = "Not started";
    private static volatile long preauthorisationAmount = 25000L;
    private static volatile long capturedAmount;
    private static volatile boolean preauthorisationCaptured;
    private static volatile boolean preauthorisationCancelled;
    private static volatile boolean preauthorisationAdjustmentPending;

    private final Logger log = LoggerFactory.getLogger(WebhookController.class);

    private final ApplicationConfiguration applicationConfiguration;

    private final HMACValidator hmacValidator;

    @Autowired
    public WebhookController(ApplicationConfiguration applicationConfiguration, HMACValidator hmacValidator) {
        this.applicationConfiguration = applicationConfiguration;
        this.hmacValidator = hmacValidator;
    }

    // Step 16 - Validate the HMAC signature using the ADYEN_HMAC_KEY
    @PostMapping("/webhooks")
    public ResponseEntity<String> webhooks(@RequestBody String json) throws Exception {
        log.info("Received: {}", json);
        var notificationRequest = NotificationRequest.fromJson(json);
        var notificationRequestItem = notificationRequest.getNotificationItems().stream().findFirst();

        try {
            NotificationRequestItem item = notificationRequestItem.get();

            if (!hmacValidator.validateHMAC(item, this.applicationConfiguration.getAdyenHmacKey())) {
                log.warn("Could not validate HMAC signature for incoming webhook message: {}", item);
                return ResponseEntity.unprocessableEntity().build();
            }

            log.info("Received webhook with event {}", item.toString());
            processPreauthorisationWebhook(item);

            return ResponseEntity.accepted().build();
        } catch (SignatureException e) {
            return ResponseEntity.unprocessableEntity().build();
        } catch (Exception e) {
            return ResponseEntity.status(500).build();
        }
    }

    private void storeRecurringToken(NotificationRequestItem item) {
        if (!NotificationRequestItem.EVENT_CODE_AUTHORISATION.equalsIgnoreCase(item.getEventCode())) {
            return;
        }

        Map<String, String> additionalData = item.getAdditionalData();
        if (additionalData == null) {
            return;
        }

        String operationType
                = additionalData.get("tokenization.store.operationType");

        if (operationType != null) {
            log.info("Token operation type: {}", operationType);

            if ("created".equalsIgnoreCase(operationType)) {
                log.info("New subscription token created");
            }

            if ("alreadyExisting".equalsIgnoreCase(operationType)) {
                log.info("Subscription token already existed");
            }
        }

        String token = additionalData.get("recurring.recurringDetailReference");

        if (token == null || token.isBlank()) {
            token = additionalData.get("recurringDetailReference");
        }

        if (token == null || token.isBlank()) {
            token = additionalData.get("tokenization.storedPaymentMethodId");
        }

        if (token != null && !token.isBlank()) {
            storedPaymentMethodId = token;

            log.info(
                    "Stored recurring payment token: {}",
                    token
            );
        }
    }

    private void processPreauthorisationWebhook(NotificationRequestItem item) {
            String eventCode = item.getEventCode();
            if (eventCode == null) {
                return;
            }

            switch (eventCode) {
                case NotificationRequestItem.EVENT_CODE_AUTHORISATION -> handleAuthorisation(item);
                case NotificationRequestItem.EVENT_CODE_AUTHORISATION_ADJUSTMENT -> handleAuthorisationAdjustment(item);
                case NotificationRequestItem.EVENT_CODE_CAPTURE -> handleCapture(item);
                case NotificationRequestItem.EVENT_CODE_CAPTURE_FAILED -> handleCaptureFailed(item);
                case NotificationRequestItem.EVENT_CODE_CANCELLATION -> handleCancellation(item);
                case "TECHNICAL_CANCEL" -> handleTechnicalCancel(item);
                case NotificationRequestItem.EVENT_CODE_REFUND -> handleRefund(item);
                case NotificationRequestItem.EVENT_CODE_REFUND_FAILED -> handleRefundFailed(item);
                case NotificationRequestItem.EVENT_CODE_REFUNDED_REVERSED -> handleRefundedReversed(item);
                default -> {
                }
            }
        }

        private void handleAuthorisation(NotificationRequestItem item) {
            storeRecurringToken(item);

            if (pendingPreauthorisationReference == null
                    || !pendingPreauthorisationReference.equals(item.getMerchantReference())) {
                return;
            }

            lastPreauthorisationWebhookEvent = "AUTHORISATION";
            pendingPreauthorisationReference = null;
            if (item.isSuccess()) {
                preauthorisationPspReference = item.getPspReference();
                preauthorisationAmount = 250_00L;
                preauthorisationCaptured = false;
                preauthorisationCancelled = false;
                lastPreauthorisationOperationResult = "Preauthorised: $250";
                log.info("Preauthorisation created: pspReference={}", item.getPspReference());
            } else {
                lastPreauthorisationOperationResult = "Preauthorisation failed";
                log.info("Preauthorisation failed: pspReference={}", item.getPspReference());
            }
        }

        private void handleAuthorisationAdjustment(NotificationRequestItem item) {
            if (!isCurrentPreauthorisation(item)) {
                return;
            }

            preauthorisationAdjustmentPending = false;
            lastPreauthorisationWebhookEvent = "AUTHORISATION_ADJUSTMENT";
            if (item.isSuccess()) {
                preauthorisationAmount = 500_00L;
                lastPreauthorisationOperationResult = "Authorization adjusted to $500";
                log.info("Authorisation adjusted: pspReference={}", preauthorisationPspReference);
            } else {
                lastPreauthorisationOperationResult = "Authorization adjustment failed";
                log.info("Authorisation adjustment failed: pspReference={}", preauthorisationPspReference);
            }
        }

        private void handleCapture(NotificationRequestItem item) {
            if (!isCurrentPreauthorisation(item)) {
                return;
            }

            lastPreauthorisationWebhookEvent = "CAPTURE";
            if (item.isSuccess()) {
                preauthorisationCaptured = true;
                capturedAmount = item.getAmount() == null || item.getAmount().getValue() == null
                        ? preauthorisationAmount
                        : item.getAmount().getValue();
                lastPreauthorisationOperationResult = "Payment captured";
                log.info("Capture successful: pspReference={}", preauthorisationPspReference);
            } else {
                lastPreauthorisationOperationResult = "Capture failed";
                log.info("Capture failed: pspReference={}", preauthorisationPspReference);
            }
        }

        private void handleCaptureFailed(NotificationRequestItem item) {
            if (!isCurrentPreauthorisation(item)) {
                return;
            }

            lastPreauthorisationWebhookEvent = "CAPTURE_FAILED";
            lastPreauthorisationOperationResult = "Capture failed";
            log.info("Capture failed: pspReference={}", preauthorisationPspReference);
        }

        private void handleCancellation(NotificationRequestItem item) {
            if (!isCurrentPreauthorisation(item)) {
                return;
            }

            lastPreauthorisationWebhookEvent = "CANCELLATION";
            if (item.isSuccess()) {
                preauthorisationCancelled = true;
                lastPreauthorisationOperationResult = "Authorization cancelled";
            } else {
                lastPreauthorisationOperationResult = "Authorization cancellation failed";
            }
            log.info("Cancellation received: pspReference={}, success={}",
                    preauthorisationPspReference, item.isSuccess());
        }

        private void handleTechnicalCancel(NotificationRequestItem item) {
            if (!isCurrentPreauthorisation(item)) {
                return;
            }

            lastPreauthorisationWebhookEvent = "TECHNICAL_CANCEL";
            preauthorisationCancelled = true;
            lastPreauthorisationOperationResult = "Authorization cancelled";
            log.info("Technical cancel received: pspReference={}", preauthorisationPspReference);
        }

        private void handleRefund(NotificationRequestItem item) {
            if (!isCurrentPreauthorisation(item)) {
                return;
            }

            lastPreauthorisationWebhookEvent = "REFUND";
            if (item.isSuccess()) {
                lastPreauthorisationOperationResult = "Refund submitted";
                log.info("Refund successful: pspReference={}", preauthorisationPspReference);
            } else {
                lastPreauthorisationOperationResult = "Refund failed";
                log.info("Refund failed: pspReference={}", preauthorisationPspReference);
            }
        }

        private void handleRefundFailed(NotificationRequestItem item) {
            if (!isCurrentPreauthorisation(item)) {
                return;
            }

            lastPreauthorisationWebhookEvent = "REFUND_FAILED";
            lastPreauthorisationOperationResult = "Refund failed";
            log.info("Refund failed: pspReference={}", preauthorisationPspReference);
        }

        private void handleRefundedReversed(NotificationRequestItem item) {
            if (!isCurrentPreauthorisation(item)) {
                return;
            }

            lastPreauthorisationWebhookEvent = "REFUNDED_REVERSED";
            lastPreauthorisationOperationResult = "Refund reversed";
            log.info("Refund reversed: pspReference={}", preauthorisationPspReference);
        }

        private boolean isCurrentPreauthorisation(NotificationRequestItem item) {
            if (preauthorisationPspReference == null) {
                return false;
            }
            return preauthorisationPspReference.equals(item.getPspReference())
                    || preauthorisationPspReference.equals(item.getOriginalReference())
                    || pendingPreauthorisationReference != null
                    && pendingPreauthorisationReference.equals(item.getMerchantReference());
        }

        public static synchronized boolean startPreauthorisation(String merchantReference) {
            if (pendingPreauthorisationReference != null
                    || preauthorisationPspReference != null) {
                return false;
            }

            pendingPreauthorisationReference = merchantReference;
            preauthorisationPspReference = null;
            lastPreauthorisationWebhookEvent = "None";
            lastPreauthorisationOperationResult = "Waiting for AUTHORISATION webhook";
            preauthorisationAmount = 25000L;
            capturedAmount = 0L;
            preauthorisationCaptured = false;
            preauthorisationCancelled = false;
            preauthorisationAdjustmentPending = false;
            return true;
        }

        public static synchronized void abandonPreauthorisation(String merchantReference) {
            if (merchantReference.equals(pendingPreauthorisationReference)) {
                pendingPreauthorisationReference = null;
                lastPreauthorisationOperationResult = "Preauthorisation request failed";
            }
        }

        public static boolean canCreatePreauthorisation() {
            return pendingPreauthorisationReference == null && preauthorisationPspReference == null;
        }

        public static void setLastPreauthorisationOperationResult(String result) {
            lastPreauthorisationOperationResult = result;
        }

        public static String getPreauthorisationPspReference() {
            return preauthorisationPspReference;
        }

        public static String getLastPreauthorisationWebhookEvent() {
            return lastPreauthorisationWebhookEvent;
        }

        public static String getLastPreauthorisationOperationResult() {
            return lastPreauthorisationOperationResult;
        }

        public static long getPreauthorisationAmount() {
            return preauthorisationAmount;
        }

        public static long getCapturedAmount() {
            return capturedAmount;
        }

        public static boolean isPreauthorisationCaptured() {
            return preauthorisationCaptured;
        }

        public static boolean isPreauthorisationCancelled() {
            return preauthorisationCancelled;
        }

        public static void setPreauthorisationAdjustmentPending(boolean pending) {
            preauthorisationAdjustmentPending = pending;
        }

        public static boolean isPreauthorisationAdjustmentPending() {
            return preauthorisationAdjustmentPending;
        }

    public static String getStoredPaymentMethodId() {
        return storedPaymentMethodId;
    }

    public static void clearStoredPaymentMethodId() {
        storedPaymentMethodId = null;
    }
}
