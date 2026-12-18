package fr.openent.nextcloud;

import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import fr.openent.nextcloud.security.ProviderAccess;
import fr.openent.nextcloud.controller.DocumentsController;
import fr.openent.nextcloud.controller.NextcloudController;
import fr.openent.nextcloud.controller.UserController;
import fr.openent.nextcloud.controller.NextcloudDesktopController;
import fr.openent.nextcloud.events.NextcloudRepositoryEvents;
import fr.openent.nextcloud.service.ServiceFactory;
import fr.wseduc.mongodb.MongoDb;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.ext.web.client.WebClient;
import io.vertx.ext.web.client.WebClientOptions;
import org.entcore.common.http.BaseServer;
import org.entcore.common.neo4j.Neo4j;
import org.entcore.common.sql.Sql;
import org.entcore.common.storage.Storage;
import org.entcore.common.storage.StorageFactory;

public class Nextcloud extends BaseServer {

	public static final int TIMEOUT_VALUE = 30000;
	public static final String DB_SCHEMA = "nextcloud";

	@Override
	public void start(Promise<Void> startPromise) throws Exception {
    final Promise<Void> promise = Promise.promise();
    super.start(promise);
    promise.future()
      .compose(e -> this.initNextcloud())
      .onComplete(startPromise);
  }

  public Future<Void> initNextcloud() {
		final NextcloudProviderRegistry providerRegistry;
		try {
			providerRegistry = NextcloudProviderRegistry.fromConfig(config);
		} catch (IllegalArgumentException e) {
			return Future.failedFuture(e);
		}

		return StorageFactory.build(vertx, config)
      .compose(storageFactory -> {
        final Storage storage = storageFactory.getStorage();

        ServiceFactory serviceFactory = new ServiceFactory(vertx, storage, Neo4j.getInstance(), Sql.getInstance(),
          MongoDb.getInstance(), initWebClient(), providerRegistry);

        // filters are instantiated by the framework when the controllers are added
        ProviderAccess.init(providerRegistry);
        addController(new NextcloudController(serviceFactory));
        addController(new UserController(serviceFactory));
        addController(new DocumentsController(serviceFactory));
        addController(new NextcloudDesktopController(serviceFactory));
        setRepositoryEvents(new NextcloudRepositoryEvents());
        return Future.succeededFuture();
      });
	}

	private WebClient initWebClient() {
		WebClientOptions options = new WebClientOptions()
				.setConnectTimeout(Nextcloud.TIMEOUT_VALUE);
		return WebClient.create(vertx, options);
	}

}
