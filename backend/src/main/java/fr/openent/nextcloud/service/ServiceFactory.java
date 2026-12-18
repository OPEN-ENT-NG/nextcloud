package fr.openent.nextcloud.service;

import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import fr.openent.nextcloud.service.impl.DefaultDocumentsService;
import fr.openent.nextcloud.service.impl.DefaultTokenProviderService;
import fr.openent.nextcloud.service.impl.DefaultUserService;
import fr.wseduc.mongodb.MongoDb;
import io.vertx.core.Vertx;
import io.vertx.core.eventbus.EventBus;
import io.vertx.ext.web.client.WebClient;
import org.entcore.common.bus.WorkspaceHelper;
import org.entcore.common.neo4j.Neo4j;
import org.entcore.common.sql.Sql;
import org.entcore.common.storage.Storage;


public class ServiceFactory {
    private final Vertx vertx;
    private final Storage storage;
    private final MongoDb mongoDb;
    private final NextcloudProviderRegistry providerRegistry;
    private final WebClient webClient;

    public ServiceFactory(Vertx vertx, Storage storage, Neo4j neo4j, Sql sql, MongoDb mongoDb, WebClient webClient,
                          NextcloudProviderRegistry providerRegistry) {
        this.vertx = vertx;
        this.storage = storage;
        this.mongoDb = mongoDb;
        this.providerRegistry = providerRegistry;
        this.webClient = webClient;
    }

    public UserService userService() {
        return new DefaultUserService(this);
    }
    public DocumentsService documentsService() {
        return new DefaultDocumentsService(this);
    }

    public TokenProviderService tokenProviderService() {
        return new DefaultTokenProviderService(webClient);
    }

    // Helpers

    public WebClient webClient() {
        return this.webClient;
    }

    public Storage storage() {
        return this.storage;
    }

    public WorkspaceHelper workspaceHelper() {
        return new WorkspaceHelper(eventBus(), storage);
    }

    public NextcloudProviderRegistry providerRegistry() { return this.providerRegistry; }

    public EventBus eventBus() {
        return this.vertx.eventBus();
    }

    public Vertx vertx() {
        return this.vertx;
    }

    public MongoDb mongoDb() {
        return this.mongoDb;
    }
}
