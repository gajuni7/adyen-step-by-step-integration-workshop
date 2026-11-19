import { PaymentService } from './services/payment.service.js';

const clientKey = document.getElementById('clientKey').innerHTML;
const { AdyenCheckout, Dropin } = window.AdyenWeb;
let isPaymentInProgress = false;
const isSubscriptionSetup = new URLSearchParams(window.location.search).get('flow') === 'subscription';
const isPreauthorisation = new URLSearchParams(window.location.search).get('flow') === 'preauthorisation';

async function startCheckout() {
  const paymentContainer = document.querySelector('#payment');
  if (!paymentContainer) {
    return;
  }

  try {
    const paymentMethodsResponse = await PaymentService.getPaymentMethods();
    const amount = isSubscriptionSetup
      ? { value: 0, currency: 'EUR' }
      : isPreauthorisation
        ? { value: 25000, currency: 'USD' }
        : getCartAmount();
    const checkoutConfiguration = {
      ...createCheckoutConfiguration(paymentMethodsResponse, amount),
      ...createPaymentConfiguration(),
    };

    const checkout = await AdyenCheckout(checkoutConfiguration);

    new Dropin(checkout, {
      paymentMethodsConfiguration: createPaymentMethodsConfiguration(),
    }).mount('#payment');
  } catch (error) {
    console.error(error);
    alert('Error occurred. Look at console for details.');
  }
}

function getCartAmount() {
  const amount = new URLSearchParams(window.location.search).get('amount');
  const numericAmount = Number(amount);

  if (!amount || !Number.isFinite(numericAmount) || numericAmount <= 0) {
    throw new Error('The cart total is missing or invalid.');
  }

  return {
    value: Math.round(numericAmount * 100),
    currency: 'EUR',
  };
}

function createCheckoutConfiguration(paymentMethodsResponse, amount) {
  return {
    paymentMethodsResponse,
    clientKey,
    amount,
    locale: 'en_US',
    countryCode: 'NL',
    environment: 'test',
    showPayButton: true,
    translations: {
      'en-US': {
        'creditCard.securityCode.label': 'CVV/CVC',
      },
    },
  };
}

function createPaymentConfiguration() {
  return {
    beforeSubmit: (state, component, actions) => {
      console.info('beforeSubmit', state, component, actions);
      if (isPaymentInProgress) {
        actions.reject();
        return;
      }

      isPaymentInProgress = true;
      actions.resolve(state.data);
    },
    onSubmit: async (state, component, actions) => {
      console.info('onSubmit', state, component, actions);
      try {
        const paymentData = {
          ...state.data,
          amount: isSubscriptionSetup
            ? { value: 0, currency: 'EUR' }
            : isPreauthorisation
              ? { value: 25000, currency: 'USD' }
              : getCartAmount(),
          countryCode: 'NL',
          shopperReference: 'shopperReference',
          shopperEmail: 'example@email.com',
          lineItems: isPreauthorisation
            ? [{
              quantity: 1,
              taxPercentage: 2100,
              amountIncludingTax: 50000,
              imageUrl: 'https://adyen.com',
              description: 'Sunglasses',
              id: 'preauthorisation-sunglasses',
              productUrl: 'https://adyen.com',
            }]
            : [
              {
                quantity: 1,
                taxPercentage: 2100,
                amountIncludingTax: 4999,
                imageUrl: 'https://adyen.com',
                description: 'The best sunglasses',
                id: 'uniqueId-1',
                productUrl: 'https://adyen.com',
              },
              {
                quantity: 1,
                taxPercentage: 2100,
                amountIncludingTax: 4999,
                imageUrl: 'https://adyen.com',
                description: 'The best headphones',
                id: 'uniqueId-2',
                productUrl: 'https://adyen.com',
              },
            ],
        };
        const response = isSubscriptionSetup
          ? await PaymentService.createSubscription(paymentData)
          : isPreauthorisation
            ? await PaymentService.createPreauthorisation(paymentData)
            : await PaymentService.makePayment(paymentData);

        if (!response.resultCode) {
          isPaymentInProgress = false;
          actions.reject();
          return;
        }

        actions.resolve({
          resultCode: response.resultCode,
          action: response.action,
          order: response.order,
        });
      } catch (error) {
        console.error(error);
        isPaymentInProgress = false;
        actions.reject();
      }
    },
    onAdditionalDetails: async (state, component, actions) => {
      console.info('onAdditionalDetails', state, component);
      try {
        const response = await PaymentService.makePaymentDetails(state.data);

        if (!response.resultCode) {
          console.warn('reject');
          isPaymentInProgress = false;
          actions.reject();
          return;
        }

        actions.resolve({ resultCode: response.resultCode });
      } catch (error) {
        console.error(error);
        isPaymentInProgress = false;
        actions.reject();
      }
    },
    onPaymentCompleted: (result, component) => {
      console.info('onPaymentCompleted', result, component);
      isPaymentInProgress = false;
      handleOnPaymentCompleted(result);
    },
    onPaymentFailed: (result, component) => {
      console.info('onPaymentFailed', result, component);
      isPaymentInProgress = false;
      handleOnPaymentFailed(result);
    },
    onError: (error, component) => {
      console.error('onError', error.name, error.message, error.stack, component);
      window.location.href = isSubscriptionSetup
        ? '/subscriptions/result?operation=create&status=error'
        : isPreauthorisation ? '/preauthorisation' : '/result/error';
    },
  };
}

function createPaymentMethodsConfiguration() {
  return {
    card: {
      showBrandIcon: true,
      hasHolderName: true,
      holderNameRequired: true,
      name: 'Credit or debit card',
      billingAddressRequired: true,
      placeholders: {
        cardNumber: '1234 5678 9012 3456',
        expiryDate: 'MM/YY',
        securityCodeThreeDigits: '123',
        securityCodeFourDigits: '1234',
        holderName: 'Developer Relations Team',
      },
    },
  };
}

// Step 10 - Function to handle payment completion redirects
function handleOnPaymentCompleted(response) {
  if (isPreauthorisation) {
    window.location.href = '/preauthorisation';
    return;
  }

  if (isSubscriptionSetup) {
    const status = response.resultCode === 'Authorised'
      ? 'success'
      : ['Received', 'Pending'].includes(response.resultCode) ? 'pending' : 'error';
    const params = new URLSearchParams({
      operation: 'create',
      status,
    });
    window.location.href = `/subscriptions/result?${params}`;
    return;
  }

  switch (response.resultCode) {
    case 'Authorised':
      window.location.href = '/result/success';
      break;
    case 'Pending':
    case 'Received':
      window.location.href = '/result/pending';
      break;
    default:
      window.location.href = '/result/error';
      break;
  }
}

// Step 10 - Function to handle payment failure redirects
function handleOnPaymentFailed(response) {
  if (isPreauthorisation) {
    window.location.href = '/preauthorisation';
    return;
  }

  if (isSubscriptionSetup) {
    const status = ['Cancelled', 'Refused'].includes(response.resultCode) ? 'failed' : 'error';
    const params = new URLSearchParams({
      operation: 'create',
      status,
    });
    window.location.href = `/subscriptions/result?${params}`;
    return;
  }

  switch (response.resultCode) {
    case 'Cancelled':
    case 'Refused':
      window.location.href = '/result/failed';
      break;
    default:
      window.location.href = '/result/error';
      break;
  }
}

startCheckout();
