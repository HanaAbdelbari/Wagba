# restaurant-portal-service

Restaurants, menus, option groups and server-side price quotes for Wagba.

- Port: 5002
- Database: `restaurant_portal_db` (PostgreSQL)
- Swagger UI: http://localhost:5002/swagger-ui.html

## Requirements
Java 21, PostgreSQL, RabbitMQ. The service only verifies tokens: start `users-service` once so it creates `keys/public.pem` in the repository root.

## Setup
1. Create the database (run as the postgres user, one statement at a time):
   ```sql
   CREATE ROLE restaurant_user LOGIN PASSWORD 'dev_password';
   CREATE DATABASE restaurant_portal_db OWNER restaurant_user;
   ```
2. Run `RestaurantPortalServiceApplication` with the working directory set to the repository root (so `keys/public.pem` is found). Flyway creates the schema.
3. Check http://localhost:5002/actuator/health

## Who can do what
| Role | Can do |
|---|---|
| Anyone | Browse approved restaurants, menus and items |
| RestaurantUser | Register a restaurant, manage its hours, availability, menu and options (only its own) |
| SuperAdmin | Review restaurants: approve, reject, suspend, reactivate |
| Another service | Ask for a price quote with the `X-Internal-Key` header |

A restaurant is public only when it is **Approved** and its owner is not suspended. Hidden restaurants answer 404 to everyone except their owner and SuperAdmins.

## Main endpoints
| Area | Endpoints |
|---|---|
| Owner | `POST /restaurants`, `GET /restaurants/mine`, `PATCH /restaurants/{id}`, `PUT /restaurants/{id}/working-hours`, `PUT /restaurants/{id}/availability` |
| Menu | `POST /restaurants/{id}/categories`, `PATCH`/`DELETE /categories/{id}`, `POST /restaurants/{id}/items`, `PATCH`/`DELETE /items/{id}`, `PUT /items/{id}/availability` |
| Options | `POST /items/{id}/option-groups`, `PATCH`/`DELETE /option-groups/{id}`, `POST /option-groups/{id}/options`, `PATCH`/`DELETE /options/{id}` |
| Public | `GET /restaurants`, `GET /restaurants/{id}`, `GET /restaurants/{id}/menu`, `GET /items/{id}` |
| Admin | `GET /admin/restaurants`, `GET /admin/restaurants/{id}`, `POST /admin/restaurants/{id}/approve\|reject\|suspend\|reactivate` |
| Internal | `POST /internal/catalog/quote` (never expose it through the API Gateway) |

Money is always an integer in minor units (`15000` = 150.00) and the currency belongs to the restaurant. Deleting a category, item, option group or option archives it.

## Price quote
`POST /internal/catalog/quote` receives the restaurant, the items, quantities and chosen option ids. It returns names and prices read from the database, never from the caller. A refused quote answers `422` with the full list of problems in `errors[].code`: `RESTAURANT_UNAVAILABLE`, `RESTAURANT_NOT_ACCEPTING_ORDERS`, `RESTAURANT_CLOSED`, `ITEM_NOT_FOUND`, `ITEM_UNAVAILABLE`, `OPTION_NOT_FOUND`, `OPTION_SELECTION_TOO_FEW`, `OPTION_SELECTION_TOO_MANY`, `OPTION_GROUP_UNSATISFIABLE`. A quote is a snapshot: the caller must store it, because prices can change afterwards.

## Events (RabbitMQ exchange `wagba.events`, topic)
Published through the outbox, in the same transaction as the change:

| Event | Routing key |
|---|---|
| RestaurantSubmitted | `restaurant.submitted` |
| RestaurantUpdated | `restaurant.updated` |
| RestaurantAvailabilityChanged | `restaurant.availability.changed` |
| RestaurantApproved / Rejected / Suspended / Reactivated | `restaurant.approved` / `.rejected` / `.suspended` / `.reactivated` |
| RestaurantVisibilityChanged | `restaurant.visibility.changed` |
| MenuItemCreated / MenuItemUpdated | `menu.item.created` / `menu.item.updated` |
| ItemPriceChanged | `item.price.changed` |
| ItemAvailabilityChanged | `item.availability.changed` |
| ItemOptionsChanged | `item.options.changed` |

Consumed: `user.status.changed` from users-service, on queue `restaurant-portal.user-events`. It hides the restaurants of a suspended owner and shows them again on reactivation. Duplicates and out-of-order events are ignored. Invalid messages, and messages that keep failing, go to `restaurant-portal.user-events.dlq`.

## Configuration
| Property | Meaning |
|---|---|
| `wagba.jwt.issuer`, `wagba.jwt.public-key-path` | how user tokens are verified |
| `wagba.internal.api-key` | key for `/internal/**`, at least 16 characters. Set `WAGBA_INTERNAL_API_KEY` outside development |
| `wagba.outbox.*` | publisher on/off, poll interval, batch size, retention days |
| `wagba.consumers.enabled`, `wagba.consumers.retry-backoff-ms` | event consumers and their retry pauses |
| `springdoc.*` | set `api-docs.enabled` and `swagger-ui.enabled` to `false` in production |

## Tests
Create the test database once:
```sql
CREATE DATABASE restaurant_portal_test_db OWNER restaurant_user;
```
Then run `.\mvnw.cmd -pl services/restaurant-portal-service test`. Unit tests need nothing; integration tests (`*IntegrationTest`) use the test database and do not need RabbitMQ.