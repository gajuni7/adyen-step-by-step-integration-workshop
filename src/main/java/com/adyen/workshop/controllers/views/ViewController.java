package com.adyen.workshop.controllers.views;

import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import com.adyen.workshop.configurations.ApplicationConfiguration;
import com.adyen.workshop.controllers.WebhookController;


@Controller
public class ViewController {
    private final Logger log = LoggerFactory.getLogger(ViewController.class);

    private final ApplicationConfiguration applicationConfiguration;

    public ViewController(ApplicationConfiguration applicationConfiguration) {
        this.applicationConfiguration = applicationConfiguration;
    }

    @GetMapping("/")
    public String index() {
        return "index";
    }

    @GetMapping("/preview")
    public String preview(@RequestParam String type, Model model) {
        model.addAttribute("type", type);
        return "preview";
    }

    @GetMapping("/checkout")
    public String checkout(@RequestParam(defaultValue = "dropin") String type, Model model) {
        model.addAttribute("type", type);
        model.addAttribute("clientKey", this.applicationConfiguration.getAdyenClientKey());
        return "checkout";
    }

    @GetMapping("/subscriptions")
    public String subscriptions(Model model) {
        model.addAttribute("hasSubscriptionToken", WebhookController.getStoredPaymentMethodId() != null);
        return "subscriptions";
    }

    @GetMapping("/preauthorisation")
    public String preauthorisation(Model model) {
        model.addAttribute("preauthorisationPspReference", WebhookController.getPreauthorisationPspReference());
        model.addAttribute("lastWebhookEvent", WebhookController.getLastPreauthorisationWebhookEvent());
        model.addAttribute("lastOperationResult", WebhookController.getLastPreauthorisationOperationResult());
        model.addAttribute("hasPreauthorisation", WebhookController.getPreauthorisationPspReference() != null);
        model.addAttribute("canCreatePreauthorisation", WebhookController.canCreatePreauthorisation());
        model.addAttribute("isPreauthorisationCaptured", WebhookController.isPreauthorisationCaptured());
        model.addAttribute("isPreauthorisationCancelled", WebhookController.isPreauthorisationCancelled());
        model.addAttribute("isPreauthorisationAdjustmentPending",
                WebhookController.isPreauthorisationAdjustmentPending());
        return "preauthorisation";
    }

    @GetMapping("/subscriptions/result")
    public String subscriptionResult(
            @RequestParam String operation,
            @RequestParam String status,
            Model model) {
        if (!operation.matches("create|cancel|charge")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid subscription operation");
        }

        String normalizedStatus = status.toLowerCase(Locale.ROOT);
        if (!normalizedStatus.matches("success|pending|failed|error")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid subscription status");
        }

        String message = switch (operation + ":" + normalizedStatus) {
            case "create:success" -> "The subscription was created successfully.";
            case "cancel:success" -> "Your subscription has been cancelled.";
            case "charge:success" -> "Subscription payment completed successfully.";
            case "create:pending" -> "The subscription setup is pending.";
            case "charge:pending" -> "Subscription payment is pending.";
            case "create:failed" -> "The subscription could not be created.";
            case "charge:failed", "charge:error" -> "Subscription payment could not be processed.";
            case "create:error" -> "An error occurred while creating the subscription.";
            default -> "An error occurred while cancelling the subscription.";
        };

        model.addAttribute("message", message);
        model.addAttribute("status", normalizedStatus);
        return "subscriptions-result";
    }

    @GetMapping("/result/{type}")
    public String result(@PathVariable String type, Model model) {
        model.addAttribute("type", type);
        return "result";
    }

    @GetMapping("/redirect")
    public String redirect(Model model) {
        model.addAttribute("clientKey", this.applicationConfiguration.getAdyenClientKey());
        return "redirect";
    }
}
