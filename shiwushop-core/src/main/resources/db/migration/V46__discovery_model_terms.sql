-- Split model numbers from adjacent Chinese text before indexing whole terms.
ALTER TABLE products
    ADD COLUMN discovery_model_terms VARCHAR(100) GENERATED ALWAYS AS
        (REGEXP_REPLACE(name, '[^a-zA-Z0-9]+', ' ')) STORED,
    ADD FULLTEXT INDEX ft_products_discovery_model_terms (discovery_model_terms);

ALTER TABLE shops
    ADD COLUMN discovery_model_terms VARCHAR(100) GENERATED ALWAYS AS
        (REGEXP_REPLACE(name, '[^a-zA-Z0-9]+', ' ')) STORED,
    ADD FULLTEXT INDEX ft_shops_discovery_model_terms (discovery_model_terms);

ALTER TABLE brands
    ADD COLUMN discovery_model_terms VARCHAR(50) GENERATED ALWAYS AS
        (REGEXP_REPLACE(name, '[^a-zA-Z0-9]+', ' ')) STORED,
    ADD FULLTEXT INDEX ft_brands_discovery_model_terms (discovery_model_terms);
