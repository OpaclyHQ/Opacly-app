# OPACLY Data Models

## User
- `id` (UUID / Firebase UID)
- `role` (admin | vendor | customer)
- `email`, `phone`, `name`

## Parking Spot
- `id` (UUID)
- `vendor_id`
- `name`, `address`, `city`
- `latitude`, `longitude`
- `price_per_hour`
- `total_slots`, `available_slots`

## Booking
- `id` (UUID)
- `customer_id`, `spot_id`, `vendor_id`
- `start_time`, `end_time`
- `status` (pending | active | completed | cancelled)
- `total_price`

## Wallet/Transaction
- `id` (UUID)
- `user_id`
- `amount`, `type` (credit | debit)
- `status`
