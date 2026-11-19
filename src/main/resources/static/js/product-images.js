document.addEventListener('error', (event) => {
    const image = event.target;
    if (!(image instanceof HTMLImageElement) || !image.dataset.imageFallback) {
        return;
    }

    const fallback = new URL(image.dataset.imageFallback, document.baseURI).href;
    delete image.dataset.imageFallback;
    if (image.src !== fallback) {
        image.src = fallback;
    }
}, true);
