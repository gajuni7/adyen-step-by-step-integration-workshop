import { PaymentService } from './services/payment.service.js';

const pspReference = document.getElementById('preauthorisation-psp-reference');
const lastWebhookEvent = document.getElementById('last-webhook-event');
const lastOperationResult = document.getElementById('last-operation-result');
const adjustButton = document.getElementById('adjust-amount');
const captureButton = document.getElementById('capture');
const cancelButton = document.getElementById('cancel');
const refundButton = document.getElementById('refund');
const createButton = document.getElementById('create-preauthorisation');

async function refreshPreauthorisationStatus() {
  try {
    const status = await PaymentService.getPreauthorisationStatus();
    pspReference.textContent = status.pspReference || 'Not available yet';
    lastWebhookEvent.textContent = status.lastWebhookEvent;
    lastOperationResult.textContent = status.lastOperationResult;

    const hasPreauthorisation = Boolean(status.pspReference);
    createButton.disabled = !status.canCreate;
    adjustButton.disabled = !hasPreauthorisation || status.captured || status.cancelled
      || status.adjustmentPending;
    captureButton.disabled = !hasPreauthorisation || status.captured || status.adjustmentPending;
    cancelButton.disabled = !hasPreauthorisation || status.captured || status.cancelled;
    refundButton.disabled = !status.canRefund;
  } catch (error) {
    console.error('Could not refresh preauthorisation status', error);
  }
}

async function submitOperation(button, operation) {
  button.disabled = true;
  try {
    await operation();
  } catch (error) {
    console.error('Preauthorisation operation failed', error);
    lastOperationResult.textContent = 'The operation could not be submitted.';
  }
  await refreshPreauthorisationStatus();
}

adjustButton.addEventListener('click', () => {
  submitOperation(adjustButton, () => PaymentService.modifyPreauthorisationAmount());
});

captureButton.addEventListener('click', () => {
  submitOperation(captureButton, () => PaymentService.capturePreauthorisation());
});

cancelButton.addEventListener('click', () => {
  submitOperation(cancelButton, () => PaymentService.cancelPreauthorisation());
});

refundButton.addEventListener('click', () => {
  submitOperation(refundButton, () => PaymentService.refundPreauthorisation());
});

refreshPreauthorisationStatus();
window.setInterval(refreshPreauthorisationStatus, 2000);
