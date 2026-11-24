const search = document.querySelector('#query');
const suggestions = document.querySelector('#suggestions');
const storageKey = 'bestdeal-recent-searches';

if (search && suggestions) {
    try {
        const stored = JSON.parse(localStorage.getItem(storageKey) || '[]');
        const recent = Array.isArray(stored) ? stored.filter(value => typeof value === 'string').slice(0, 6) : [];
        const defaults = Array.from(suggestions.options, option => option.value);
        for (const value of new Set(recent)) {
            if (!defaults.includes(value)) {
                const option = document.createElement('option');
                option.value = value;
                suggestions.append(option);
            }
        }
        search.form.addEventListener('submit', () => {
            const value = search.value.trim();
            if (value) {
                try {
                    localStorage.setItem(storageKey, JSON.stringify([value, ...recent.filter(term => term !== value)].slice(0, 6)));
                } catch {
                    // Searching still works when storage is unavailable or full.
                }
            }
        });
    } catch {
        // The curated suggestions work without browser storage.
    }
}

const skeleton = document.querySelector('[data-skeleton]');
if (skeleton) {
    document.querySelectorAll('form[data-lookup]').forEach(form => {
        form.addEventListener('submit', () => {
            skeleton.hidden = false;
            form.setAttribute('aria-busy', 'true');
        });
    });
    window.addEventListener('pageshow', () => {
        skeleton.hidden = true;
        document.querySelectorAll('form[aria-busy]').forEach(form => form.removeAttribute('aria-busy'));
    });
}

const retailerLabels = {
    amazon_in: 'Amazon India', apollo_247: 'Apollo 24/7', apollo_pharmacy: 'Apollo Pharmacy',
    bigbasket: 'BigBasket', dmart: 'DMart Ready', instamart: 'Swiggy Instamart',
    jiomart: 'JioMart', tata_1mg: 'Tata 1mg', flipkart_minutes: 'Flipkart Minutes'
};
const label = key => retailerLabels[key] || key.replaceAll('_', ' ').replace(/\b\w/g, letter => letter.toUpperCase());

for (const group of document.querySelectorAll('[data-filter-group]')) {
    const controls = group.querySelector('[data-controls]');
    if (!controls) continue;
    const container = group.querySelector('[data-items]');
    const empty = group.querySelector('[data-filter-empty]');
    const items = Array.from(container.querySelectorAll('[data-item]'));
    const filters = Array.from(controls.querySelectorAll('[data-filter]'));
    const sort = controls.querySelector('[data-sort]');
    const values = (item, key) => (item.dataset[key] || '').split(key === 'retailers' ? ',' : '\0').filter(Boolean);
    for (const filter of filters) {
        const key = filter.dataset.filter;
        const options = new Set(items.flatMap(item => values(item, key)));
        for (const value of [...options].sort((a, b) => a.localeCompare(b))) {
            const option = document.createElement('option');
            option.value = value;
            option.textContent = key === 'retailers' ? label(value) : value;
            filter.append(option);
        }
    }
    const priceSort = sort.querySelector('[value="price"]');
    if (priceSort && !items.some(item => item.dataset.price)) {
        priceSort.disabled = true;
    }
    controls.hidden = false;
    const comparators = {
        price: (a, b) => (Number(a.dataset.price) || Infinity) - (Number(b.dataset.price) || Infinity),
        retailer: (a, b) => a.dataset.retailer.localeCompare(b.dataset.retailer),
        retailers: (a, b) => Number(b.dataset.retailerCount) - Number(a.dataset.retailerCount)
    };
    controls.addEventListener('change', () => {
        let visible = 0;
        const ordered = [...items];
        if (comparators[sort.value]) ordered.sort(comparators[sort.value]);
        for (const item of ordered) {
            item.hidden = !filters.every(filter =>
                !filter.value || values(item, filter.dataset.filter).includes(filter.value));
            visible += Number(!item.hidden);
            container.append(item);
        }
        empty.hidden = visible !== 0;
    });
}
