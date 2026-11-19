import { HttpClient } from './httpClient.js';

export const PaymentService = {
  getPaymentMethods() {
    return HttpClient.post('/api/paymentMethods');
  },

  makePayment(paymentData) {
    return HttpClient.post('/api/payments', paymentData);
  },

  createSubscription(paymentData) {
    return HttpClient.post('/api/subscription-create', paymentData);
  },

  createPreauthorisation(paymentData) {
    return HttpClient.post('/api/preauthorisation', paymentData);
  },

  modifyPreauthorisationAmount() {
    return HttpClient.post('/api/modify-amount');
  },

  capturePreauthorisation() {
    return HttpClient.post('/api/capture');
  },

  cancelPreauthorisation() {
    return HttpClient.post('/api/cancel');
  },

  refundPreauthorisation() {
    return HttpClient.post('/api/refund');
  },

  getPreauthorisationStatus() {
    return HttpClient.get('/api/preauthorisation/status');
  },

  chargeSubscription() {
    return HttpClient.post('/api/subscription-payment');
  },

  cancelSubscription() {
    return HttpClient.post('/api/subscription-cancel');
  },

  makePaymentDetails(details) {
    return HttpClient.post('/api/payments/details', details);
  },
};
