const checkoutLinks = document.querySelectorAll('.cart-footer a');

checkoutLinks.forEach((checkoutLink) => {
  checkoutLink.addEventListener('click', (event) => {
    const amountElement = document.querySelector('.cart-footer-amount');
    const amount = amountElement.textContent.trim();
    const numericAmount = Number(amount);

    if (!Number.isFinite(numericAmount) || numericAmount <= 0) {
      event.preventDefault();
      console.error('The cart total is missing or invalid.');
      return;
    }

    event.preventDefault();
    const checkoutUrl = new URL(checkoutLink.href);
    checkoutUrl.searchParams.set('amount', amount);
    window.location.assign(checkoutUrl);
  });
});
