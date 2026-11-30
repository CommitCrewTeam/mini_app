# config_service

Config Server runs on `http://localhost:6001` with the native profile. Kafka consumer groups are configured centrally in `config-repo`, selected by each client's `spring.application.name`.

From the repository root, run `.\gradlew.bat :config_service:bootRun`, then start Inventory and Notification in separate terminals.

| Application | Configuration | Consumer group |
| --- | --- | --- |
| inventory_service | `config-repo/inventory_service.yml` | `inventory-reserve-stock-v1` |
| notification_service | `config-repo/notification_service.yml` | `notification_service` |

Both clients use a required `spring.config.import` and Spring Cloud Config Client. They fail startup if Config Server is unavailable; there is no local default group. The listener annotations resolve `${spring.kafka.consumer.group-id}` from the loaded configuration. Existing group names are preserved so existing committed offsets remain applicable.

Gateway currently uses its own local routes with Config Client disabled. Its existing `config-repo/api_gateway.yml` is still available from Config Server but is not imported by the gateway's default configuration.

CONFIG_USER and CONFIG_PASSWORD configure the existing Basic authentication on server and clients. CONFIG_REPO_PATH overrides the configuration directory; defaults support both module and repository-root working directories. CONFIG_URL on Inventory and Notification defaults to `http://localhost:6001`.

Read `/inventory_service/default` and `/notification_service/default` using Config Server credentials and inspect `spring.kafka.consumer.group-id` in `propertySources`. Edit the corresponding YAML file and restart the consuming service to apply changes. No refresh endpoint or dynamic listener restart is configured. Changing a group name creates a different consumer group and can replay messages according to `auto-offset-reset`.

Unit/database tests disable Config Client so they do not require a running Config Server. The Config Server integration test starts a real HTTP server and verifies both group configurations:

```powershell
.\gradlew.bat :config_service:test
```

See [gateway documentation](../api_gateway/README.md) for all ports and public URL conventions.
