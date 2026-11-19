const recentButton = document.getElementById('check-recent-prices');
if (recentButton) {
    recentButton.addEventListener('click', async () => {
        const status = document.getElementById('recent-status');
        const results = document.getElementById('recent-results');
        recentButton.disabled = true;
        recentButton.textContent = 'Checking recent prices…';
        results.replaceChildren();
        status.textContent = 'Loading recorded price observations…';
        const money = value => new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' }).format(value);
        try {
            const response = await fetch(recentButton.dataset.url, {
                method: 'POST',
                headers: { 'X-Requested-With': 'BestDealCalculator' }
            });
            if (!response.ok) {
                const error = await response.json().catch(() => ({}));
                throw new Error(error.message || 'Recent prices are unavailable. Please try again later.');
            }
            const data = await response.json();
            status.textContent = data.offers.length
                ? 'Verified product observations retrieved.'
                : 'No verified recent prices found for this exact product and variant.';
            for (const offer of data.offers) {
                const row = document.createElement('div');
                row.className = 'comparison-row';
                const retailer = document.createElement('strong');
                retailer.textContent = offer.retailer;
                const price = document.createElement('strong');
                price.textContent = money(offer.price);
                const time = document.createElement('time');
                time.dateTime = offer.observedAt;
                time.textContent = 'Observed ' + new Date(offer.observedAt).toLocaleString()
                    + (offer.pincode ? ' · Location ' + offer.pincode : ' · Location unavailable');
                row.append(retailer, price, time);
                if (offer.url) {
                    const link = document.createElement('a');
                    link.href = offer.url;
                    link.target = '_blank';
                    link.rel = 'noopener noreferrer';
                    link.className = 'store-button';
                    link.textContent = 'View Store';
                    row.append(link);
                }
                results.append(row);
            }
            const note = document.createElement('p');
            note.className = 'data-note';
            note.textContent = 'Retrieved ' + new Date(data.retrievedAt).toLocaleString()
                + '. Credits charged for this retrieval: ' + (data.creditsUsed ?? 'unavailable') + '. Results are cached for 24 hours.';
            results.append(note);
            if (data.savings !== null) {
                const summary = document.createElement('p');
                summary.className = 'savings-box';
                summary.textContent = 'Cheapest recorded retailer: ' + data.cheapestRetailer
                    + '. Difference from highest: ' + money(data.savings) + ' (' + data.percentage + '%).';
                results.append(summary);
            } else if (data.offers.length) {
                const comparison = document.createElement('p');
                comparison.textContent = 'No verified cross-store comparison available for the same location and observation day.';
                results.append(comparison);
            }
        } catch (error) {
            status.textContent = error.message || 'Recent-price request failed. Please try again later.';
        } finally {
            recentButton.disabled = false;
            recentButton.textContent = 'Check Recent Prices';
        }
    });
}
