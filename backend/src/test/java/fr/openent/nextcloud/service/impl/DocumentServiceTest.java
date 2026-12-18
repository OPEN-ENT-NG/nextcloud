package fr.openent.nextcloud.service.impl;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.config.NextcloudHostProviders;
import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import fr.openent.nextcloud.core.constants.Field;
import fr.openent.nextcloud.helper.Attachment;
import fr.openent.nextcloud.helper.Metadata;
import fr.openent.nextcloud.model.UserNextcloud;
import fr.openent.nextcloud.service.DocumentsService;
import fr.openent.nextcloud.service.ServiceFactory;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.buffer.impl.BufferImpl;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import io.vertx.ext.web.client.HttpRequest;
import io.vertx.ext.web.client.WebClient;
import org.entcore.common.sql.Sql;
import org.entcore.common.storage.Storage;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import org.mockito.Mockito;
import org.powermock.api.mockito.PowerMockito;
import org.powermock.core.classloader.annotations.PrepareForTest;
import org.powermock.modules.junit4.PowerMockRunner;
import org.powermock.modules.junit4.PowerMockRunnerDelegate;
import org.powermock.reflect.Whitebox;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

@RunWith(PowerMockRunner.class)
@PowerMockRunnerDelegate(VertxUnitRunner.class)
@PrepareForTest({DefaultDocumentsService.class})
public class DocumentServiceTest {

    private Vertx vertx;
    private WebClient webClient;

    private DocumentsService documentService;
    private ServiceFactory serviceFactory;
    private Storage storage;
    private NextcloudConfig provider;

    @Before
    public void setUp() {
        vertx = Vertx.vertx();
        webClient = Mockito.spy(WebClient.create(vertx));
        JsonObject config = new JsonObject();
        config
                .put(Field.NEXTCLOUDHOST, "nextcloud:8080/")
                .put(Field.ADMINCREDENTIAL, new JsonObject().put(Field.USERNAME, "test").put(Field.PASSWORD, "test"))
                .put(Field.ENDPOINT, new JsonObject().put(Field.OCS_ENDPOINT_API, "ocs").put(Field.WEBDAV_ENDPOINT_API, "webdav"));
        NextcloudConfig nextcloudConfig = new NextcloudConfig(config);
        final NextcloudProviderRegistry providerRegistry = new NextcloudProviderRegistry(Collections.singletonMap("localhost",
                new NextcloudHostProviders(NextcloudProviderRegistry.DEFAULT_PROVIDER_ID, Collections.singletonList(nextcloudConfig))));
        this.storage = Mockito.mock(Storage.class);
        serviceFactory = new ServiceFactory(vertx, this.storage, null, null, null, webClient, providerRegistry);
        PowerMockito.spy(DefaultDocumentsService.class);
        this.documentService = PowerMockito.spy(new DefaultDocumentsService(serviceFactory));
        Sql.getInstance().init(vertx.eventBus(), "fr.openent.next");
        this.provider = nextcloudConfig;
    }

    @Test
    public void testUploadFile(TestContext ctx) throws Exception {
        Async async = ctx.async();
        String filePath = "Documents/test % test";
        String encodedFilePath = "Documents/test%20%25%20test";
        String userId = "1";
        String userName = "test";
        String userToken = "token";
        String expectedURI = provider.host() + provider.webdavEndpoint() + "/" + userId + "/" + encodedFilePath;


        UserNextcloud.TokenProvider userSession = new UserNextcloud.TokenProvider();
        userSession.setUserId(userId);
        userSession.setUserName(userName);
        userSession.setToken(userToken);

        HttpRequest<Buffer> httpRequest = Mockito.spy(HttpRequest.class);
        PowerMockito.doReturn(Future.succeededFuture(filePath)).when(this.documentService, "getUniqueFileName", Mockito.any(NextcloudConfig.class), Mockito.any(), Mockito.anyString(), Mockito.eq(0));
        Mockito.doAnswer(invocation -> {
            Handler<Buffer> var2 = invocation.getArgument(1);
            var2.handle(new BufferImpl());
            return null;
        }).when(this.storage).readFile(Mockito.anyString(), Mockito.any());

        Mockito.doAnswer(invocation -> {
            String absoluteURI = invocation.getArgument(0);
            ctx.assertEquals(absoluteURI, expectedURI);
            async.complete();
            return httpRequest;
        }).when(this.webClient).putAbs(Mockito.anyString());

        Mockito.doReturn(httpRequest).when(httpRequest).basicAuthentication(Mockito.anyString(), Mockito.anyString());
        Mockito.doReturn(httpRequest).when(httpRequest).as(Mockito.any());

        Mockito.doNothing().when(httpRequest).sendBuffer(Mockito.any(), Mockito.any());
        Mockito.doNothing().when(this.storage).removeFile(Mockito.anyString(), Mockito.any());
        this.documentService.uploadFile(provider, userSession, new Attachment("id", new Metadata(new JsonObject().put(Field.FILENAMELOWER, "filename"))), null, Boolean.TRUE);

        async.awaitSuccess(10000);
    }

    @Test
    public void testUploadFileKeepsStorageFileWhenNextcloudFails(TestContext ctx) throws Exception {
        Async async = ctx.async();
        UserNextcloud.TokenProvider userSession = new UserNextcloud.TokenProvider().setUserId("1").setToken("token");
        PowerMockito.doReturn(Future.failedFuture("nextcloud unreachable")).when(this.documentService, "getUniqueFileName", Mockito.any(NextcloudConfig.class), Mockito.any(), Mockito.anyString(), Mockito.eq(0));

        this.documentService.uploadFile(provider, userSession, new Attachment("id", new Metadata(new JsonObject().put(Field.FILENAMELOWER, "filename"))), null, Boolean.FALSE)
                .onComplete(ctx.asyncAssertSuccess(result -> {
                    ctx.assertEquals("nextcloud unreachable", result.getString(Field.ERROR));
                    Mockito.verify(this.storage, Mockito.never()).removeFile(Mockito.anyString(), Mockito.any());
                    async.complete();
                }));

        async.awaitSuccess(10000);
    }

    @Test
    public void testCopyStorageFilesToNCReportsEachFile(TestContext ctx) {
        Async async = ctx.async();
        UserNextcloud.TokenProvider userSession = new UserNextcloud.TokenProvider().setUserId("1").setToken("token");
        Attachment copied = new Attachment("file-1", new Metadata(new JsonObject().put(Field.FILENAMELOWER, "copied.pdf")));
        Attachment rejected = new Attachment("file-2", new Metadata(new JsonObject().put(Field.FILENAMELOWER, "rejected.pdf")));
        Attachment failed = new Attachment("file-3", new Metadata(new JsonObject().put(Field.FILENAMELOWER, "failed.pdf")));
        Mockito.doReturn(Future.succeededFuture(new JsonObject().put(Field.STATUSCODE, 201)))
                .when(this.documentService).uploadFile(provider, userSession, copied, "Documents/Casier", Boolean.FALSE);
        Mockito.doReturn(Future.succeededFuture(new JsonObject().put(Field.STATUSCODE, 507)))
                .when(this.documentService).uploadFile(provider, userSession, rejected, "Documents/Casier", Boolean.FALSE);
        Mockito.doReturn(Future.failedFuture("File not found in storage"))
                .when(this.documentService).uploadFile(provider, userSession, failed, "Documents/Casier", Boolean.FALSE);

        this.documentService.copyStorageFilesToNC(provider, userSession, Arrays.asList(copied, rejected, failed), "/Documents/Casier/")
                .onComplete(ctx.asyncAssertSuccess(results -> {
                    ctx.assertEquals(new JsonArray()
                            .add(new JsonObject().put(Field.FILEID, "file-1").put(Field.NAME, "copied.pdf").put(Field.STATUS, Field.OK_LOWER))
                            .add(new JsonObject().put(Field.FILEID, "file-2").put(Field.NAME, "rejected.pdf").put(Field.STATUS, Field.KO_LOWER)
                                    .put(Field.ERROR, "nextcloud.upload.status.507"))
                            .add(new JsonObject().put(Field.FILEID, "file-3").put(Field.NAME, "failed.pdf").put(Field.STATUS, Field.KO_LOWER)
                                    .put(Field.ERROR, "File not found in storage")), results);
                    async.complete();
                }));

        async.awaitSuccess(10000);
    }

    @Test
    public void testListFiles(TestContext ctx) throws Exception {
        Async async = ctx.async();
        String filePath = "Documents/test % test";
        String encodedFilePath = "Documents/test%20%25%20test";
        String userId = "1";
        String userName = "test";
        String userToken = "token";
        String expectedURI = provider.host() + provider.webdavEndpoint() + "/" + userId + "/" + encodedFilePath;

        UserNextcloud.TokenProvider userSession = new UserNextcloud.TokenProvider();
        userSession.setUserId(userId);
        userSession.setUserName(userName);
        userSession.setToken(userToken);

        HttpRequest<Buffer> httpRequest = Mockito.spy(HttpRequest.class);

        Mockito.doAnswer(invocation -> {
            HttpMethod method = invocation.getArgument(0);
            String absoluteURI = invocation.getArgument(1);
            ctx.assertEquals(method, HttpMethod.PROPFIND);
            ctx.assertEquals(absoluteURI, expectedURI);
            async.complete();
            return httpRequest;
        }).when(this.webClient).requestAbs(Mockito.any(HttpMethod.class), Mockito.anyString());

        Mockito.doReturn(httpRequest).when(httpRequest).basicAuthentication(Mockito.anyString(), Mockito.anyString());
        Mockito.doReturn(httpRequest).when(httpRequest).as(Mockito.any());
        PowerMockito.doReturn("").when(documentService, "getListFilesPropsBody");
        Mockito.doNothing().when(httpRequest).sendBuffer(Mockito.any(), Mockito.any());

        this.documentService.parameterizedListFiles(provider, userSession, filePath, null);

        async.awaitSuccess(10000);
    }

    @Test
    public void testListFilesWithOAuthUsesNextcloudLogin(TestContext ctx) throws Exception {
        Async async = ctx.async();
        String expectedURI = provider.host() + provider.webdavEndpoint() + "/nuage.login/Documents";

        UserNextcloud.TokenProvider userSession = new UserNextcloud.TokenProvider()
                .setUserId("entUserId")
                .setAccessToken("accessToken")
                .setOauthUserId("nuage.login");

        HttpRequest<Buffer> httpRequest = Mockito.spy(HttpRequest.class);

        Mockito.doAnswer(invocation -> {
            ctx.assertEquals(invocation.getArgument(1), expectedURI);
            async.complete();
            return httpRequest;
        }).when(this.webClient).requestAbs(Mockito.any(HttpMethod.class), Mockito.anyString());

        Mockito.doReturn(httpRequest).when(httpRequest).bearerTokenAuthentication(Mockito.anyString());
        Mockito.doReturn(httpRequest).when(httpRequest).as(Mockito.any());
        PowerMockito.doReturn("").when(documentService, "getListFilesPropsBody");
        Mockito.doNothing().when(httpRequest).sendBuffer(Mockito.any(), Mockito.any());

        this.documentService.parameterizedListFiles(provider, userSession, "Documents", null);

        async.awaitSuccess(10000);
    }

    @Test
    public void testMoveFile(TestContext ctx) {
        Async async = ctx.async(3);
        String filePath = "Documents/test % test";
        String encodedFilePath = "Documents/test%20%25%20test";
        String userId = "1";
        String userName = "test";
        String userToken = "token";
        String expectedURI = provider.host() + provider.webdavEndpoint() + "/" + userId + "/" + encodedFilePath;
        String moveURI = "/test/" + filePath;
        String expectedMoveURI = provider.host() + provider.webdavEndpoint() + "/" + userId + "/test/" + encodedFilePath;

        UserNextcloud.TokenProvider userSession = new UserNextcloud.TokenProvider();
        userSession.setUserId(userId);
        userSession.setUserName(userName);
        userSession.setToken(userToken);

        Mockito.doReturn(Future.succeededFuture(new JsonArray().add("not empty"))).when(this.documentService).listFiles(provider, userSession, moveURI);
        this.documentService.moveDocument(provider, userSession, filePath, moveURI).onFailure(error -> {
            ctx.assertEquals(error.getMessage(), "nextcloud.file.already.exist");
            async.countDown();
        });

        Mockito.doReturn(Future.succeededFuture(new JsonArray())).when(this.documentService).listFiles(provider, userSession, moveURI);

        HttpRequest<Buffer> httpRequest = Mockito.spy(HttpRequest.class);

        Mockito.doAnswer(invocation -> {
            HttpMethod method = invocation.getArgument(0);
            String absoluteURI = invocation.getArgument(1);
            ctx.assertEquals(method, HttpMethod.MOVE);
            ctx.assertEquals(absoluteURI, expectedURI);
            async.countDown();
            return httpRequest;
        }).when(this.webClient).requestAbs(Mockito.any(HttpMethod.class), Mockito.anyString());

        Mockito.doAnswer(invocation -> {
            String headerName = invocation.getArgument(0);
            String absoluteURI = invocation.getArgument(1);
            ctx.assertEquals(headerName, "destination");
            ctx.assertEquals(absoluteURI, expectedMoveURI);
            async.countDown();
            return httpRequest;
        }).when(httpRequest).putHeader(Mockito.anyString(), Mockito.anyString());

        Mockito.doReturn(httpRequest).when(httpRequest).basicAuthentication(Mockito.anyString(), Mockito.anyString());
        Mockito.doReturn(httpRequest).when(httpRequest).as(Mockito.any());
        Mockito.doNothing().when(httpRequest).send(Mockito.any());
        this.documentService.moveDocument(provider, userSession, filePath, moveURI);

        async.awaitSuccess(5000);
    }

    @Test
    public void testDeleteDocumentPermanentlyPurgesOnlyNewTrashEntry(TestContext ctx) throws Exception {
        Async async = ctx.async();
        String path = "Documents/test%20file.txt";
        UserNextcloud.TokenProvider userSession = new UserNextcloud.TokenProvider();
        userSession.setUserId("1");

        JsonObject oldEntry = new JsonObject().put(Field.PATH, "/remote.php/dav/trashbin/1/trash/old.txt.d100");
        JsonObject newEntry = new JsonObject().put(Field.PATH, "/remote.php/dav/trashbin/1/trash/test file.txt.d200");
        Mockito.doReturn(Future.succeededFuture(new JsonArray().add(oldEntry)),
                        Future.succeededFuture(new JsonArray().add(oldEntry).add(newEntry)))
                .when(this.documentService).listTrash(provider, userSession);
        PowerMockito.doReturn(Future.succeededFuture()).when(this.documentService, "deleteDocument", provider, userSession, path);
        Mockito.doReturn(Future.succeededFuture(new JsonObject()))
                .when(this.documentService).deleteDocumentsFromTrashbin(Mockito.eq(provider), Mockito.eq(userSession), Mockito.anyList());

        Future<Void> result = Whitebox.invokeMethod(this.documentService, "deleteDocumentPermanently", provider, userSession, path);
        result.onComplete(ctx.asyncAssertSuccess(v -> {
            Mockito.verify(this.documentService).deleteDocumentsFromTrashbin(provider, userSession,
                    Collections.singletonList(newEntry.getString(Field.PATH)));
            async.complete();
        }));

        async.awaitSuccess(5000);
    }

    @Test
    public void testDeleteDocumentPermanentlyWithoutNewTrashEntry(TestContext ctx) throws Exception {
        Async async = ctx.async();
        String path = "Documents/test.txt";
        UserNextcloud.TokenProvider userSession = new UserNextcloud.TokenProvider();
        userSession.setUserId("1");

        JsonArray trash = new JsonArray().add(new JsonObject().put(Field.PATH, "/remote.php/dav/trashbin/1/trash/old.txt.d100"));
        Mockito.doReturn(Future.succeededFuture(trash)).when(this.documentService).listTrash(provider, userSession);
        PowerMockito.doReturn(Future.succeededFuture()).when(this.documentService, "deleteDocument", provider, userSession, path);

        Future<Void> result = Whitebox.invokeMethod(this.documentService, "deleteDocumentPermanently", provider, userSession, path);
        result.onComplete(ctx.asyncAssertSuccess(v -> {
            Mockito.verify(this.documentService, Mockito.never())
                    .deleteDocumentsFromTrashbin(Mockito.any(NextcloudConfig.class), Mockito.any(), Mockito.anyList());
            async.complete();
        }));

        async.awaitSuccess(5000);
    }

    @Test
    public void testDeleteDocumentPermanentlyFailsWhenDeleteFails(TestContext ctx) throws Exception {
        Async async = ctx.async();
        String path = "Documents/test.txt";
        UserNextcloud.TokenProvider userSession = new UserNextcloud.TokenProvider();
        userSession.setUserId("1");

        Mockito.doReturn(Future.succeededFuture(new JsonArray())).when(this.documentService).listTrash(provider, userSession);
        PowerMockito.doReturn(Future.failedFuture("delete failed")).when(this.documentService, "deleteDocument", provider, userSession, path);

        Future<Void> result = Whitebox.invokeMethod(this.documentService, "deleteDocumentPermanently", provider, userSession, path);
        result.onComplete(ctx.asyncAssertFailure(err -> {
            Mockito.verify(this.documentService, Mockito.never())
                    .deleteDocumentsFromTrashbin(Mockito.any(NextcloudConfig.class), Mockito.any(), Mockito.anyList());
            async.complete();
        }));

        async.awaitSuccess(5000);
    }

}
