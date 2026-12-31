# Orbit Orchestrator

Build with JDK 26+ and `mvn clean package` after installing Orbit frameworks 3.0.1-SNAPSHOT.
Set `NACOS_PASSWORD` locally. For Kubernetes, provision the `orchestrator-nacos`
Secret with key `password` in namespace `orbit`. The service listens on 30705.
The gateway strips the `/orchestrator` prefix before forwarding requests to `/api/tasks`.

## Cutover from Core

Skip the copy for new installations. Existing installations require the Core
schema through change 009 and an empty destination on the same MySQL server.

1. Back up Core. Block task HTTP traffic and stop all old Core consumers.
   Deploy the Core build without tasks. Keep the Kafka group `core-tasks` and its offsets.
2. Start Orchestrator with `SPRING_KAFKA_LISTENER_AUTO_STARTUP=false` and no
   incoming traffic. Wait for Liquibase to create the four task tables.
3. From this directory run `mysql --login-path=orbit < migration/from-core.sql`
   with source read and destination write access. Do not use --force.
   Confirm that all four source and destination counts match.
4. Restart Orchestrator without the override, enable the route and release Web.
   Verify pending counts and claims before resuming normal traffic.

The copy leaves Core tables intact. Before new writes, rollback by stopping
Orchestrator and restoring the old Core and Web builds. After new writes,
reconcile data and consumer offsets before reverting.
