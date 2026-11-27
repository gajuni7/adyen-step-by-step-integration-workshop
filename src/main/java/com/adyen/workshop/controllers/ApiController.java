package com.adyen.workshop.controllers;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.view.RedirectView;

import com.adyen.Client;
import com.adyen.model.RequestOptions;
import com.adyen.model.checkout.Amount;
import com.adyen.model.checkout.AuthenticationData;
import com.adyen.model.checkout.CardDetails;
import com.adyen.model.checkout.CheckoutPaymentMethod;
import com.adyen.model.checkout.PaymentCompletionDetails;
import com.adyen.model.checkout.PaymentDetailsRequest;
import com.adyen.model.checkout.PaymentDetailsResponse;
import com.adyen.model.checkout.PaymentAmountUpdateRequest;
import com.adyen.model.checkout.PaymentAmountUpdateResponse;
import com.adyen.model.checkout.PaymentCancelRequest;
import com.adyen.model.checkout.PaymentCancelResponse;
import com.adyen.model.checkout.PaymentCaptureRequest;
import com.adyen.model.checkout.PaymentCaptureResponse;
import com.adyen.model.checkout.PaymentMethodsRequest;
import com.adyen.model.checkout.PaymentMethodsResponse;
import com.adyen.model.checkout.PaymentRequest;
import com.adyen.model.checkout.PaymentRefundRequest;
import com.adyen.model.checkout.PaymentRefundResponse;
import com.adyen.model.checkout.PaymentResponse;
import com.adyen.service.checkout.ModificationsApi;
import com.adyen.service.checkout.PaymentsApi;
import com.adyen.service.checkout.RecurringApi;
import com.adyen.service.exception.ApiException;
import com.adyen.workshop.configurations.ApplicationConfiguration;

import jakarta.servlet.http.HttpServletRequest;

/**
 * REST controller for using the Adyen payments API.
 */
@RestController
public class ApiController {
    private static final String SUBSCRIPTION_SHOPPER_REFERENCE = "adyenWorkshopShopper";

    private final Logger log = LoggerFactory.getLogger(ApiController.class);

    private final ApplicationConfiguration applicationConfiguration;
    private final PaymentsApi paymentsApi;
    private final Client adyenClient;

    public ApiController(
            ApplicationConfiguration applicationConfiguration,
            PaymentsApi paymentsApi,
            Client adyenClient) {
        this.applicationConfiguration = applicationConfiguration;
        this.paymentsApi = paymentsApi;
        this.adyenClient = adyenClient;
    }

    // Step 0
    @GetMapping("/hello-world")
    public ResponseEntity<String> helloWorld() throws Exception {
        return ResponseEntity.ok().body("This is the 'Hello World' from the workshop - You've successfully finished step 0!");
    }

    // Step 7
    @PostMapping("/api/paymentMethods")
    public ResponseEntity<PaymentMethodsResponse> paymentMethods() throws IOException, ApiException {
        // Create a PaymentMethodsRequest object with the merchant account
        PaymentMethodsRequest paymentMethodsRequest = new PaymentMethodsRequest()
                .merchantAccount(applicationConfiguration.getAdyenMerchantAccount())
                .channel(PaymentMethodsRequest.ChannelEnum.WEB)
                .countryCode("NL");
        log.info("Requesting payment methods for merchant account: {}", applicationConfiguration.getAdyenMerchantAccount());
        // Call the paymentMethods endpoint with the request and an idempotency key
        PaymentMethodsResponse response = this.paymentsApi.paymentMethods(paymentMethodsRequest);
        log.info("Adyen returned payment methods response: {}", response);
        return ResponseEntity.ok().body(response);
    }

    // Step 9 - Implement the /payments call to Adyen.
    @PostMapping("/api/payments")
    public ResponseEntity<PaymentResponse> payments(
            @RequestHeader("Host") String host,
            @RequestBody PaymentRequest body,
            HttpServletRequest request) throws IOException, ApiException {
        String orderRef = UUID.randomUUID().toString();
        String requestOrigin = request.getScheme() + "://" + host;
        AuthenticationData authenticationData = body.getAuthenticationData();
        if (authenticationData == null) {
            authenticationData = new AuthenticationData();
        }
        if (authenticationData.getAttemptAuthentication() == null) {
            authenticationData.setAttemptAuthentication(AuthenticationData.AttemptAuthenticationEnum.ALWAYS);
        }

        PaymentRequest paymentRequest = body
                .merchantAccount(applicationConfiguration.getAdyenMerchantAccount())
                .channel(PaymentRequest.ChannelEnum.WEB)
                .reference(orderRef)
                .authenticationData(authenticationData)
                .origin(requestOrigin)
                .shopperIP(request.getRemoteAddr())
                .shopperInteraction(PaymentRequest.ShopperInteractionEnum.ECOMMERCE)
                .returnUrl(requestOrigin + "/handleShopperRedirect?orderRef=" + orderRef);

        // Idempotency key
        RequestOptions requestOptions = new RequestOptions()
                .idempotencyKey(UUID.randomUUID().toString());

        PaymentResponse response = this.paymentsApi.payments(paymentRequest, requestOptions);
        log.info("Payment response resultCode: {}", response.getResultCode());

        return ResponseEntity.ok().body(response);
    }

    @PostMapping("/api/subscription-create")
    public ResponseEntity<PaymentResponse> subscriptionCreate(
            @RequestHeader("Host") String host,
            @RequestBody PaymentRequest body,
            HttpServletRequest request) throws IOException, ApiException {
        if (body.getPaymentMethod() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing paymentMethod");
        }

        String orderRef = UUID.randomUUID().toString();
        String requestOrigin = request.getScheme() + "://" + host;
        AuthenticationData authenticationData = new AuthenticationData()
                .attemptAuthentication(AuthenticationData.AttemptAuthenticationEnum.ALWAYS);

        PaymentRequest paymentRequest = body
                .merchantAccount(applicationConfiguration.getAdyenMerchantAccount())
                .channel(PaymentRequest.ChannelEnum.WEB)
                .amount(new Amount().currency("EUR").value(0L))
                .reference(orderRef)
                // Keep this stable for this shopper and use the same value for charges and token deletion.
                .shopperReference(SUBSCRIPTION_SHOPPER_REFERENCE)
                // Request Adyen to create a reusable token from this payment method.
                .storePaymentMethod(true)
                // Mark the initial shopper-present payment as the setup for a subscription.
                .recurringProcessingModel(PaymentRequest.RecurringProcessingModelEnum.SUBSCRIPTION)
                // The shopper is present during initial token creation.
                .shopperInteraction(PaymentRequest.ShopperInteractionEnum.ECOMMERCE)
                .shopperEmail(body.getShopperEmail())
                .countryCode(body.getCountryCode())
                .browserInfo(body.getBrowserInfo())
                .origin(requestOrigin)
                .shopperIP(request.getRemoteAddr())
                .authenticationData(authenticationData)
                .returnUrl(requestOrigin + "/handleShopperRedirect?orderRef=" + orderRef + "&flow=subscription");

        RequestOptions requestOptions = new RequestOptions()
                .idempotencyKey(UUID.randomUUID().toString());
        PaymentResponse response = paymentsApi.payments(paymentRequest, requestOptions);
        log.info("Subscription token setup response: resultCode={}, pspReference={}",
                response.getResultCode(), response.getPspReference());

        return ResponseEntity.ok(response);
    }

    @PostMapping("/api/preauthorisation")
    public ResponseEntity<PaymentResponse> preauthorisation(
            @RequestHeader("Host") String host,
            @RequestBody PaymentRequest body,
            HttpServletRequest request) throws IOException, ApiException {
        if (body.getPaymentMethod() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing paymentMethod");
        }

        String merchantReference = "preauth-" + UUID.randomUUID();
        String requestOrigin = request.getScheme() + "://" + host;
        if (!WebhookController.startPreauthorisation(merchantReference)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A preauthorisation is already in progress or active");
        }

        AuthenticationData authenticationData = body.getAuthenticationData();
        if (authenticationData == null) {
            authenticationData = new AuthenticationData();
        }
        if (authenticationData.getAttemptAuthentication() == null) {
            authenticationData.setAttemptAuthentication(AuthenticationData.AttemptAuthenticationEnum.ALWAYS);
        }

        PaymentRequest paymentRequest = body
                .merchantAccount(applicationConfiguration.getAdyenMerchantAccount())
                .channel(PaymentRequest.ChannelEnum.WEB)
                .amount(new Amount().currency("USD").value(25000L))
                .reference(merchantReference)
                .origin(requestOrigin)
                .shopperIP(request.getRemoteAddr())
                .shopperInteraction(PaymentRequest.ShopperInteractionEnum.ECOMMERCE)
                .authenticationData(authenticationData)
                .putAdditionalDataItem("authorisationType", "PreAuth")
                .putAdditionalDataItem("manualCapture", "true")
                .returnUrl(requestOrigin + "/handleShopperRedirect?flow=preauthorisation");

        PaymentResponse response;
        try {
            response = paymentsApi.payments(
                    paymentRequest,
                    new RequestOptions().idempotencyKey(UUID.randomUUID().toString()));
        } catch (IOException | ApiException e) {
            WebhookController.abandonPreauthorisation(merchantReference);
            throw e;
        }
        log.info("Preauthorisation request submitted: resultCode={}, pspReference={}",
                response.getResultCode(), response.getPspReference());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/api/modify-amount")
    public ResponseEntity<PaymentAmountUpdateResponse> modifyAmount() throws IOException, ApiException {
        String pspReference = getPreauthorisationPspReference();
        if (WebhookController.isPreauthorisationCaptured()
                || WebhookController.isPreauthorisationCancelled()
                || WebhookController.isPreauthorisationRefunded()
                || WebhookController.isPreauthorisationAdjustmentPending()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The preauthorisation cannot be adjusted");
        }

        PaymentAmountUpdateRequest amountUpdateRequest = new PaymentAmountUpdateRequest()
                .merchantAccount(applicationConfiguration.getAdyenMerchantAccount())
                .reference("adjust-" + UUID.randomUUID())
                .amount(new Amount().currency("USD").value(50000L));
        WebhookController.setPreauthorisationAdjustmentPending(true);
        WebhookController.setLastPreauthorisationOperationResult(
                "Authorization adjustment submitted; waiting for AUTHORISATION_ADJUSTMENT webhook");
        PaymentAmountUpdateResponse response;
        try {
            response = new ModificationsApi(adyenClient).updateAuthorisedAmount(
                    pspReference,
                    amountUpdateRequest,
                    new RequestOptions().idempotencyKey(UUID.randomUUID().toString()));
        } catch (IOException | ApiException e) {
            WebhookController.setPreauthorisationAdjustmentPending(false);
            WebhookController.setLastPreauthorisationOperationResult("Authorization adjustment failed");
            throw e;
        }
        return ResponseEntity.ok(response);
    }

    @PostMapping("/api/capture")
    public ResponseEntity<PaymentCaptureResponse> capture() throws IOException, ApiException {
        String pspReference = getPreauthorisationPspReference();
        if (WebhookController.isPreauthorisationCaptured()
                || WebhookController.isPreauthorisationCancelled()
                || WebhookController.isPreauthorisationRefunded()
                || WebhookController.isPreauthorisationAdjustmentPending()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The preauthorisation cannot be captured");
        }

        PaymentCaptureRequest captureRequest = new PaymentCaptureRequest()
                .merchantAccount(applicationConfiguration.getAdyenMerchantAccount())
                .reference("capture-" + UUID.randomUUID())
                .amount(new Amount().currency("USD").value(WebhookController.getPreauthorisationAmount()));
        WebhookController.setLastPreauthorisationOperationResult("Capture submitted; waiting for CAPTURE webhook");
        PaymentCaptureResponse response;
        try {
            response = new ModificationsApi(adyenClient).captureAuthorisedPayment(
                    pspReference,
                    captureRequest,
                    new RequestOptions().idempotencyKey(UUID.randomUUID().toString()));
        } catch (IOException | ApiException e) {
            WebhookController.setLastPreauthorisationOperationResult("Capture failed");
            throw e;
        }
        return ResponseEntity.ok(response);
    }

    @PostMapping("/api/cancel")
    public ResponseEntity<PaymentCancelResponse> cancel() throws IOException, ApiException {
        String pspReference = getPreauthorisationPspReference();
        if (WebhookController.isPreauthorisationCaptured()
                || WebhookController.isPreauthorisationCancelled()
                || WebhookController.isPreauthorisationRefunded()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The preauthorisation cannot be cancelled");
        }

        PaymentCancelRequest cancelRequest = new PaymentCancelRequest()
                .merchantAccount(applicationConfiguration.getAdyenMerchantAccount())
                .reference("cancel-" + UUID.randomUUID());
        WebhookController.setLastPreauthorisationOperationResult(
                "Cancellation submitted; waiting for CANCELLATION webhook");
        PaymentCancelResponse response;
        try {
            response = new ModificationsApi(adyenClient).cancelAuthorisedPaymentByPspReference(
                    pspReference,
                    cancelRequest,
                    new RequestOptions().idempotencyKey(UUID.randomUUID().toString()));
        } catch (IOException | ApiException e) {
            WebhookController.setLastPreauthorisationOperationResult("Authorization cancellation failed");
            throw e;
        }
        return ResponseEntity.ok(response);
    }

    @PostMapping("/api/refund")
    public ResponseEntity<PaymentRefundResponse> refund() throws IOException, ApiException {
        String pspReference = getPreauthorisationPspReference();
        long amount = WebhookController.getCapturedAmount();
        if (!WebhookController.isPreauthorisationCaptured() || amount <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The preauthorisation has not been captured");
        }
        if (!WebhookController.beginPreauthorisationRefund()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A refund is already pending or has already been submitted");
        }

        PaymentRefundRequest refundRequest = new PaymentRefundRequest()
                .merchantAccount(applicationConfiguration.getAdyenMerchantAccount())
                .reference("refund-" + UUID.randomUUID())
                .amount(new Amount().currency("USD").value(amount));
        WebhookController.setLastPreauthorisationOperationResult("Refund submitted; waiting for REFUND webhook");
        PaymentRefundResponse response;
        try {
            response = new ModificationsApi(adyenClient).refundCapturedPayment(
                    pspReference,
                    refundRequest,
                    new RequestOptions().idempotencyKey(UUID.randomUUID().toString()));
        } catch (IOException | ApiException e) {
            WebhookController.failPreauthorisationRefund();
            throw e;
        }
        return ResponseEntity.ok(response);
    }

    @GetMapping("/api/preauthorisation/status")
    public ResponseEntity<Map<String, Object>> preauthorisationStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("pspReference", WebhookController.getPreauthorisationPspReference());
        status.put("lastWebhookEvent", WebhookController.getLastPreauthorisationWebhookEvent());
        status.put("lastOperationResult", WebhookController.getLastPreauthorisationOperationResult());
        status.put("captured", WebhookController.isPreauthorisationCaptured());
        status.put("cancelled", WebhookController.isPreauthorisationCancelled());
        status.put("adjustmentPending", WebhookController.isPreauthorisationAdjustmentPending());
        status.put("refundPending", WebhookController.isPreauthorisationRefundPending());
        status.put("canRefund", WebhookController.isPreauthorisationCaptured()
                && !WebhookController.isPreauthorisationRefunded()
                && !WebhookController.isPreauthorisationRefundPending()
                && WebhookController.getCapturedAmount() > 0);
        status.put("canCreate", WebhookController.canCreatePreauthorisation());
        return ResponseEntity.ok(status);
    }

    @PostMapping("/api/preauthorisation/reset")
    public ResponseEntity<Map<String, Boolean>> resetPreauthorisation() {
        WebhookController.resetPreauthorisation();
        WebhookController.publishPreauthorisationStatusChanged();
        return ResponseEntity.ok(Map.of("reset", true));
    }

    private String getPreauthorisationPspReference() {
        String pspReference = WebhookController.getPreauthorisationPspReference();
        if (pspReference == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No preauthorisation is available");
        }
        return pspReference;
    }

    @PostMapping("/api/subscription-payment")
    public ResponseEntity<PaymentResponse> subscriptionPayment() throws IOException, ApiException {
        String storedPaymentMethodId = WebhookController.getStoredPaymentMethodId();
        if (storedPaymentMethodId == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No subscription token is available");
        }

        CardDetails cardDetails = new CardDetails()
                .storedPaymentMethodId(storedPaymentMethodId)
                .type(CardDetails.TypeEnum.SCHEME);
        CheckoutPaymentMethod paymentMethod = new CheckoutPaymentMethod(cardDetails);
        PaymentRequest paymentRequest = new PaymentRequest()
                .merchantAccount(applicationConfiguration.getAdyenMerchantAccount())
                .amount(new Amount().currency("EUR").value(5L))
                .reference(UUID.randomUUID().toString())
                .paymentMethod(paymentMethod)
                .shopperReference(SUBSCRIPTION_SHOPPER_REFERENCE)
                .recurringProcessingModel(PaymentRequest.RecurringProcessingModelEnum.SUBSCRIPTION)
                .shopperInteraction(PaymentRequest.ShopperInteractionEnum.CONTAUTH);
        RequestOptions requestOptions = new RequestOptions()
                .idempotencyKey(UUID.randomUUID().toString());

        PaymentResponse response = paymentsApi.payments(paymentRequest, requestOptions);
        log.info("Subscription payment response resultCode: {}", response.getResultCode());

        return ResponseEntity.ok(response);
    }

    @PostMapping("/api/subscription-cancel")
    public ResponseEntity<Void> subscriptionCancel() throws IOException, ApiException {
        String storedPaymentMethodId = WebhookController.getStoredPaymentMethodId();
        if (storedPaymentMethodId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No subscription token is available");
        }

        RecurringApi recurringApi = new RecurringApi(adyenClient);
        recurringApi.deleteTokenForStoredPaymentDetails(
                storedPaymentMethodId,
                SUBSCRIPTION_SHOPPER_REFERENCE,
                applicationConfiguration.getAdyenMerchantAccount(),
                new RequestOptions().idempotencyKey(UUID.randomUUID().toString()));
        WebhookController.clearStoredPaymentMethodId();
        log.info("Subscription token deleted");

        return ResponseEntity.noContent().build();
    }

    // Step 13 - Handle details call (triggered after Native 3DS2 flow)
    @PostMapping("/api/payments/details")
    public ResponseEntity<PaymentDetailsResponse> paymentsDetails(@RequestBody PaymentDetailsRequest detailsRequest) throws IOException, ApiException {
        RequestOptions requestOptions = new RequestOptions()
                .idempotencyKey(UUID.randomUUID().toString());

        PaymentDetailsResponse response = this.paymentsApi.paymentsDetails(detailsRequest, requestOptions);
        log.info("Payment details response resultCode: {}", response.getResultCode());

        return ResponseEntity.ok().body(response);
    }

    // Step 14 - Handle Redirect 3DS2 during payment.
    @GetMapping("/handleShopperRedirect")
    public RedirectView redirect(
            @RequestHeader("Host") String host,
            HttpServletRequest request,
            @RequestParam(required = false) String payload,
            @RequestParam(required = false) String redirectResult,
            @RequestParam(required = false) String flow) throws IOException, ApiException {
        PaymentCompletionDetails completionDetails = new PaymentCompletionDetails();

        if (redirectResult != null && !redirectResult.isBlank()) {
            completionDetails.redirectResult(redirectResult);
        } else if (payload != null && !payload.isBlank()) {
            completionDetails.payload(payload);
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing redirectResult or payload");
        }

        PaymentDetailsRequest paymentDetailsRequest = new PaymentDetailsRequest()
                .details(completionDetails);
        PaymentDetailsResponse response = this.paymentsApi.paymentsDetails(paymentDetailsRequest);
        log.info("PaymentsDetailsResponse {}", response);

        if (response.getResultCode() == null) {
            throw new IllegalStateException("Payment details response did not contain a result code");
        }

        String resultCode = String.valueOf(response.getResultCode());
        String resultPage = switch (resultCode.toUpperCase(Locale.ROOT)) {
            case "AUTHORISED" -> "success";
            case "PENDING", "RECEIVED" -> "pending";
            case "REFUSED" -> "failed";
            default -> "error";
        };

        String redirectUrl;
        if ("subscription".equals(flow)) {
            String subscriptionStatus = switch (resultCode.toUpperCase(Locale.ROOT)) {
                case "AUTHORISED" -> "success";
                case "PENDING", "RECEIVED" -> "pending";
                case "REFUSED" -> "failed";
                default -> "error";
            };
            redirectUrl = request.getScheme() + "://" + host
                    + "/subscriptions/result?operation=create&status=" + subscriptionStatus;
        } else if ("preauthorisation".equals(flow)) {
            redirectUrl = request.getScheme() + "://" + host + "/preauthorisation";
        } else {
            redirectUrl = request.getScheme() + "://" + host
                    + "/result/" + resultPage
                    + "?reason=" + URLEncoder.encode(resultCode, StandardCharsets.UTF_8);
        }
        return new RedirectView(redirectUrl);
    }
}
