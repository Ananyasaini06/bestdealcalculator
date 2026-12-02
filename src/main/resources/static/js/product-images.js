document.addEventListener('error', (event) => {
    const image = event.target;
    if (!(image instanceof HTMLImageElement) || !image.dataset.imageFallback) {
        return;
    }

    if (image.dataset.imageAlternates) {
        const [next, ...remaining] = image.dataset.imageAlternates.split(' ');
        image.dataset.imageAlternates = remaining.join(' ');
        image.src = next;
        return;
    }

    if (image.hasAttribute('data-historical-image-required')) {
        const card = image.closest('.product-card');
        const grid = card?.parentElement;
        const resultsSection = grid?.closest('.results-section');
        if (card && grid && resultsSection) {
            card.remove();
            const count = grid.querySelectorAll('.product-card').length;
            resultsSection.querySelector('[data-historical-result-count]').textContent = `${count} products found`;
            resultsSection.querySelector('[data-historical-empty]').hidden = count !== 0;
            return;
        }
    }

    const fallback = new URL(image.dataset.imageFallback, document.baseURI).href;
    delete image.dataset.imageFallback;
    if (image.dataset.imageUnavailable) {
        image.alt = image.dataset.imageUnavailable;
    }
    if (image.src !== fallback) {
        image.src = fallback;
    }
}, true);
