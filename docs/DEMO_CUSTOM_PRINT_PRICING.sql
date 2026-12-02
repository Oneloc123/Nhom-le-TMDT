-- LOCAL DEMO ONLY. Review shop identities and illustrative prices before running.
-- Does not overwrite an existing profile, including inactive profiles.
START TRANSACTION;
INSERT INTO shop_print_price_profiles (
 shop_id, printing_method, material, material_price_per_gram,
 material_density_g_cm3, machine_cost_per_hour, deposition_rate_cm3_per_hour,
 minimum_order_price, production_days, is_active
)
SELECT s.shop_id, 'FDM', 'PLA', 700.00, 1.24, 20000.00, 15.00, 15000.00, 4, 1
FROM print_shops s
WHERE ((s.shop_id=11 AND s.slug='sample-3d-hanoi-layer-lab')
 OR (s.shop_id=23168 AND s.slug='ui-seed-shop-058'))
AND s.verification_status='VERIFIED'
AND (s.status IS NULL OR s.status='ACTIVE')
AND NOT EXISTS (
 SELECT 1 FROM shop_print_price_profiles p
 WHERE p.shop_id=s.shop_id AND p.printing_method='FDM' AND p.material='PLA'
);
SELECT profile_id, shop_id, printing_method, material, is_active
FROM shop_print_price_profiles WHERE shop_id IN (11,23168);
COMMIT;
