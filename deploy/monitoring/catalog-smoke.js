import { check } from 'k6';
import http from 'k6/http';

const baseUrl = (__ENV.BASE_URL || '').replace(/\/+$/, '');
if (!/^https?:\/\//.test(baseUrl) || !__ENV.CATALOG_DATA) {
    throw new Error('Set BASE_URL and CATALOG_DATA to the test API and catalog JSON.');
}

const catalog = JSON.parse(open(__ENV.CATALOG_DATA));
const search = catalog.search.cases.find(item => item.id === 'samla-model');
const detail = catalog.detail.cases.find(item => item.sample === search.id);
const query = Object.entries(search.query)
    .map(([key, value]) => encodeURIComponent(key) + '=' + encodeURIComponent(value))
    .join('&');
const searchUrl = baseUrl + catalog.search.path + '?' + query;

export const options = {
    scenarios: {
        smoke: { executor: 'shared-iterations', vus: 1, iterations: 1, maxDuration: '30s' },
    },
    systemTags: ['name', 'status', 'method', 'scenario', 'expected_response'],
    thresholds: {
        checks: ['rate==1'],
        http_req_failed: ['rate==0'],
    },
};

export default function () {
    const first = http.get(searchUrl, { tags: { name: 'search' }, timeout: '8s' });
    const fetchedFirst = check(first, {
        'first search page': res => res.status === search.expectedStatus
            && res.json('code') === 200
            && res.json('data.items').length === search.expectedItemsPerPage
            && res.json('data.hasMore') === true
            && Boolean(res.json('data.nextCursor')),
    });

    if (fetchedFirst) {
        const cursor = encodeURIComponent(first.json('data.nextCursor'));
        const nextUrl = searchUrl + '&' + catalog.search.cursor.requestParameter + '=' + cursor;
        const next = http.get(nextUrl, { tags: { name: 'pagination' }, timeout: '8s' });
        check(next, {
            'second search page': res => res.status === search.expectedStatus
                && res.json('code') === 200
                && res.json('data.items').length === search.expectedItemsPerPage,
        });
    }

    const detailUrl = baseUrl + catalog.detail.pathTemplate.replace('{id}', String(detail.id));
    const product = http.get(detailUrl, { tags: { name: 'detail' }, timeout: '8s' });
    check(product, {
        'product detail': res => res.status === detail.expectedStatus
            && res.json('code') === 200 && Boolean(res.json('data')),
    });
}
