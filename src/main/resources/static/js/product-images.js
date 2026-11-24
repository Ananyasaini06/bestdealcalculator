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

    const fallback = new URL(image.dataset.imageFallback, document.baseURI).href;
    delete image.dataset.imageFallback;
    if (image.dataset.imageUnavailable) {
        image.alt = image.dataset.imageUnavailable;
    }
    if (image.src !== fallback) {
        image.src = fallback;
    }
}, true);
