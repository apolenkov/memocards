# Configuration Matrix

| Key | Default | Profile | Owner | Notes |
|-----|---------|---------|-------|-------|
| app.cache.user.ttl-minutes | 30 | all | App | Caffeine user cache TTL |
| app.cache.user.max-size | 1000 | all | App | Caffeine user cache size |
| app.cache.known-cards.ttl-ms | 300000 | all | App | Session cache TTL |
| app.cache.known-cards.max-size | 1000 | all | App | Session cache size |
| app.ui.search.debounceMs | 300 | all | App | Debounce for search inputs |
| spring.threads.virtual.enabled | true | prod | App | Virtual threads (SB 3.2+) |
| server.servlet.session.cookie.secure (`SESSION_COOKIE_SECURE`) | false | all; true in the prod env template | Ops | Secure flag on the session cookie; set true behind HTTPS |
| app.seed.demo.enabled (`SEED_DEMO_DATA`) | false | dev, test, prod | Ops | Creates the demo users and decks; passwords from `DEMO_ADMIN_PASSWORD` and `DEMO_USER_PASSWORD`, required when on; `env.sample` turns it on |
| server.forward-headers-strategy (`SERVER_FORWARD_HEADERS_STRATEGY`) | native | all | Ops | Client address and https from X-Forwarded-* sent by Traefik, an internal address; Traefik keeps the headers nginx sets (`forwardedHeaders.trustedIPs`) |
| management.endpoints.web.exposure.include | health,info,metrics,prometheus | all | App | Health and info are public; prometheus is scraped inside the Docker network and blocked by the edge proxy; the rest needs ADMIN |
