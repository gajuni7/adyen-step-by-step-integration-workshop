import { PaymentService } from './services/payment.service.js';

async function chargeSubscription() {
  let status = 'error';

  try {
    const payment = await PaymentService.chargeSubscription();
    switch (payment.resultCode) {
      case 'Authorised':
        status = 'success';
        break;
      case 'Pending':
      case 'Received':
        status = 'pending';
        break;
      case 'Refused':
        status = 'failed';
        break;
    }
  } catch (error) {
    console.error('Subscription payment failed', error);
  }

  const params = new URLSearchParams({
    operation: 'charge',
    status,
  });
  window.location.href = `/subscriptions/result?${params}`;
}

document.getElementById('charge-subscription')?.addEventListener('click', () => {
  chargeSubscription();
});

document.getElementById('cancel-subscription')?.addEventListener('click', () => {
  cancelSubscription();
});

async function cancelSubscription() {
  let status = 'error';

  try {
    await PaymentService.cancelSubscription();
    status = 'success';
  } catch (error) {
    console.error('Subscription cancellation failed', error);
  }

  const params = new URLSearchParams({
    operation: 'cancel',
    status,
  });
  window.location.href = `/subscriptions/result?${params}`;
}
