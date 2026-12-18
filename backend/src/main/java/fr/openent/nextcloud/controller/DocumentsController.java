package fr.openent.nextcloud.controller;

import fr.openent.nextcloud.Nextcloud;
import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import fr.openent.nextcloud.core.constants.Field;
import fr.openent.nextcloud.core.exceptions.SessionMissingException;
import fr.openent.nextcloud.helper.Attachment;
import fr.openent.nextcloud.helper.Metadata;
import fr.openent.nextcloud.helper.ProviderEventHelper;
import fr.openent.nextcloud.helper.ProviderRequestHelper;
import fr.openent.nextcloud.helper.StringHelper;
import fr.openent.nextcloud.security.ProviderAccess;
import fr.openent.nextcloud.service.DocumentsService;
import fr.openent.nextcloud.service.ServiceFactory;
import fr.openent.nextcloud.service.UserService;
import fr.wseduc.rs.*;
import fr.wseduc.security.ActionType;
import fr.wseduc.security.SecuredAction;
import io.vertx.core.eventbus.EventBus;
import io.vertx.core.eventbus.Message;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.entcore.common.controller.ControllerHelper;
import org.entcore.common.events.EventStore;
import org.entcore.common.events.EventStoreFactory;
import org.entcore.common.http.filter.ResourceFilter;
import org.entcore.common.storage.Storage;
import org.entcore.common.user.UserUtils;
import org.entcore.common.utils.StringUtils;

import java.util.List;
import java.util.stream.Collectors;

public class DocumentsController extends ControllerHelper {

    private final DocumentsService documentsService;
    private final NextcloudProviderRegistry providerRegistry;
    private final UserService userService;
    private final Storage storage;
    private final ProviderEventHelper eventHelper;
    public static final String RESOURCE_DOC = "document";
    public static final String RESOURCE_FOLDER = "folder";
    public static final String BUS_ADDRESS = "fr.openent.nextcloud";
    private static final String COPY_FROM_STORAGE_ACTION = "copyFromStorage";
    private static final String PATH_INVALID = "nextcloud.path.invalid";
    private final EventBus eventBus;

    public DocumentsController(ServiceFactory serviceFactory) {
        this.documentsService = serviceFactory.documentsService();
        this.providerRegistry = serviceFactory.providerRegistry();
        this.userService = serviceFactory.userService();
        this.storage = serviceFactory.storage();
        final EventStore eventStore = EventStoreFactory.getFactory().getEventStore(Nextcloud.class.getSimpleName());
        this.eventHelper = new ProviderEventHelper(eventStore, Nextcloud.class.getSimpleName());
        this.eventBus = serviceFactory.eventBus();

        initializeEventBusConsumers();
    }

    @Get("/files/user/:userid")
    @ApiDoc("API to list file/folder")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void listFiles(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        final String path = request.getParam(Field.PATH);
        UserUtils.getUserInfos(eb, request, user ->
                userService.getRequiredUserSession(provider, user.getUserId())
                        .compose(userSession -> documentsService.listFiles(provider, userSession, path))
                        .onSuccess(files -> {
                            renderJson(request, new JsonObject().put(Field.DATA, files));
                            if (StringUtils.isEmpty(path)) eventHelper.onAccess(request, provider);
                        })
                        .onFailure(err -> renderFailure(request, err, () -> renderError(request))));
    }

    @Get("/files/user/:userid/file/:fileName/download")
    @ApiDoc("API to get or download file")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void getFile(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        String fileName = StringHelper.decodeUrlForNc(request.getParam(Field.FILENAME));
        String path = request.getParam(Field.PATH);
        String contentType = request.getParam(Field.CONTENTTYPE);
        boolean isFolder = Boolean.parseBoolean(request.getParam(Field.ISFOLDER));
        UserUtils.getUserInfos(eb, request, user ->
                userService.getRequiredUserSession(provider, user.getUserId())
                        .onSuccess(userSession -> {
                            if (isFolder) {
                                documentsService.getFolder(provider, userSession, path)
                                        .onSuccess(zipBuffer -> {
                                            HttpServerResponse resp = request.response();
                                            resp.putHeader("Content-Type", "application/octet-stream")
                                                    .putHeader("Content-Disposition", "attachment; filename=\" "+ fileName +" .zip\"")
                                                    .putHeader("Content-Description", "File Transfer")
                                                    .putHeader("Content-Transfer-Encoding", "binary");
                                            resp.end(zipBuffer);
                                        })
                                        .onFailure(err -> renderFailure(request, err, () -> renderError(request)));
                            } else {
                                documentsService.getFile(provider, userSession, StringHelper.encodeUrlForNc(path))
                                        .onSuccess(fileResponse -> {
                                            HttpServerResponse resp = request.response();
                                            resp.putHeader("Content-type", contentType + "; charset=utf-8")
                                                    .putHeader("Content-Disposition", "attachment; filename=" + fileName);
                                            resp.end(fileResponse.body());
                                        })
                                        .onFailure(err -> renderFailure(request, err, () -> renderError(request)));
                            }
                        })
                        .onFailure(err -> renderFailure(request, err, () -> renderError(request))));
    }

    @Get("/files/user/:userid/multiple/download")
    @ApiDoc("API to download multiple files")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void downloadMultipleFile(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        String path = request.getParam(Field.PATH);
        List<String> files = request.params().getAll(Field.FILE);
        if ((path != null && !path.isEmpty()) && (files != null && !files.isEmpty())) {
            UserUtils.getUserInfos(eb, request, user ->
                    userService.getRequiredUserSession(provider, user.getUserId())
                            .compose(userSession -> documentsService.getFiles(provider, userSession, path, files))
                            .onSuccess(zipBuffer -> {
                                HttpServerResponse resp = request.response();
                                resp.putHeader("Content-Disposition", "attachment; filename=\"" + Field.ARCHIVE + ".zip\"");
                                resp.putHeader("Content-Type", "application/octet-stream");
                                resp.putHeader("Content-Description", "File Transfer");
                                resp.putHeader("Content-Transfer-Encoding", "binary");
                                resp.end(zipBuffer);
                            })
                            .onFailure(err -> renderFailure(request, err, () -> renderError(request))));
        } else {
            badRequest(request);
        }
    }

    @Put("/files/user/:userid/move")
    @ApiDoc("Move documents file")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void moveDocuments(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        String path = request.getParam(Field.PATH);
        String destPath = request.getParam(Field.DESTPATH);
        if ((path != null && !path.isEmpty()) && (destPath != null && !destPath.isEmpty())) {
            UserUtils.getUserInfos(eb, request, user ->
                    userService.getRequiredUserSession(provider, user.getUserId())
                            .compose(userSession -> {
                                        return documentsService.moveDocument(provider, userSession, path, destPath);
                                    }
                            )
                            .onSuccess(res -> renderJson(request, res))
                            .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.MESSAGE, err.getMessage())))));
        } else {
            badRequest(request);
        }
    }


    @Delete("/files/user/:userid/delete")
    @ApiDoc("delete documents API")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void deleteDocuments(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        List<String> paths = request.params().getAll(Field.PATH);
        if ((paths != null && !paths.isEmpty())) {
            UserUtils.getUserInfos(eb, request, user ->
                    userService.getRequiredUserSession(provider, user.getUserId())
                            .compose(userSession -> documentsService.deleteDocuments(provider, userSession, paths))
                            .onSuccess(res -> renderJson(request, res))
                            .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.MESSAGE, err.getMessage())))));
        } else {
            badRequest(request);
        }
    }

    @Delete("/files/user/:userid/trash/delete-documents")
    @ApiDoc("Delete documents from trash")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void deleteDocumentsFromTrashbin(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        List<String> paths = request.params().getAll(Field.PATH);
        if ((paths != null && !paths.isEmpty())) {
            UserUtils.getUserInfos(eb, request, user -> userService.getRequiredUserSession(provider, user.getUserId())
                    .compose(userSession -> documentsService.deleteDocumentsFromTrashbin(provider,
                            userSession, paths))
                    .onSuccess(res -> renderJson(request, res))
                    .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.MESSAGE, err.getMessage())))));
        } else {
            badRequest(request);
        }
    }

    @Put("/files/user/:userid/restore")
    @ApiDoc("Restore documents from trash")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void restoreDocuments(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        List<String> paths = request.params().getAll(Field.PATH);
        if ((paths != null && !paths.isEmpty())) {
            UserUtils.getUserInfos(
                    eb,
                    request,
                    user -> userService
                            .getRequiredUserSession(provider, user.getUserId())
                            .compose(userSession -> documentsService.restoreDocuments(provider,
                                    userSession,
                                    paths))
                            .onSuccess(res -> renderJson(request, new JsonObject().put(Field.STATUS, Field.OK)))
                            .onFailure(err -> renderFailure(request, err, () -> renderError(request,
                                    new JsonObject().put(Field.MESSAGE, err.getMessage())))));
        } else {
            badRequest(request);
        }
    }

    @Get("/files/user/:userid/trash")
    @ApiDoc("API to list trash files")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void listTrash(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        UserUtils.getUserInfos(eb, request, user -> userService.getRequiredUserSession(provider, user.getUserId())
                .compose(userSession -> documentsService.listTrash(provider, userSession))
                .onSuccess(res -> renderJson(request, res))
                .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.MESSAGE, err.getMessage())))));
    }

    @Delete("/files/user/:userid/trash/delete")
    @ApiDoc("delete trash API")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void deleteTrash(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        UserUtils.getUserInfos(eb, request, user ->
                userService.getRequiredUserSession(provider, user.getUserId())
                        .compose(userSession -> documentsService.deleteTrash(provider, userSession))
                        .onSuccess(res -> renderJson(request, new JsonObject().put(Field.STATUS, Field.OK)))
                        .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.MESSAGE, err.getMessage())))));
    }

    @Put("/files/user/:userid/upload")
    @ApiDoc("Upload file")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void uploadDocuments(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        request.pause();
        UserUtils.getUserInfos(eb, request, user ->
                userService.getRequiredUserSession(provider, user.getUserId())
                        .compose(userSession -> {
                            request.resume();
                            return documentsService.uploadStreamedMultipleFiles(provider, Field.FILECOUNT, request, userSession, vertx);
                        })
                        .onSuccess(res -> {
                            renderJson(request, res);
                            eventHelper.onCreateResource(request, RESOURCE_DOC, provider);
                        })
                        .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.ERROR, err.getMessage())))));

    }

    @Put("/files/user/:userid/move/workspace")
    @ApiDoc("Move a file from Nextcloud to ENT workspace")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void moveToWorkspace(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        List<String> listFiles = request.params().getAll(Field.PATH);
        String parentId = request.params().get(Field.PARENTID);
        if (Boolean.FALSE.equals(listFiles.isEmpty()))
            UserUtils.getUserInfos(eb, request, user ->
                userService.getRequiredUserSession(provider, user.getUserId())
                        .compose(userSession -> documentsService.moveDocumentToWorkspace(provider, userSession, user, listFiles, parentId))
                        .onSuccess(res -> renderJson(request, new JsonObject().put(Field.DATA, res)))
                        .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.ERROR, err.getMessage())))));
        else
            badRequest(request);
    }

    @Put("/files/user/:userid/copy/workspace")
    @ApiDoc("Copy a file from Nextcloud to ENT workspace")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void copyToWorkspace(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        List<String> listFiles = request.params().getAll(Field.PATH);
        String parentId = request.params().get(Field.PARENTID);
        // Defaults keep the historical behaviour: documents land in the user's own documents.
        String application = request.params().contains(Field.APPLICATION)
                ? request.params().get(Field.APPLICATION) : Field.APP;
        boolean protectedContent = Boolean.parseBoolean(request.params().get(Field.PROTECTED));
        if (!listFiles.isEmpty())
            UserUtils.getUserInfos(eb, request, user ->
                userService.getRequiredUserSession(provider, user.getUserId())
                        .compose(userSession -> documentsService.copyDocumentToWorkspace(provider, userSession, user, listFiles, parentId, application, protectedContent))
                        .onSuccess(res -> renderJson(request, new JsonObject().put(Field.DATA, res)))
                        .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.ERROR, err.getMessage())))));
        else
            badRequest(request);
    }

    @Put("/files/user/:userid/workspace/move/cloud")
    @ApiDoc("Move a file from ENT workspace to cloud")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void moveToCloud(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        List<String> listFiles = request.params().getAll(Field.ID);
        String parentId = request.params().get(Field.PARENTNAME);
        if (!listFiles.isEmpty())
            UserUtils.getUserInfos(eb, request, user ->
                    userService.getRequiredUserSession(provider, user.getUserId())
                            .compose(userSession -> documentsService.moveDocumentsFromWorkspaceToNC(provider, userSession, user, listFiles, parentId))
                            .onSuccess(res -> {
                                renderJson(request, res);
                                eventHelper.onCreateResource(request, RESOURCE_DOC, provider);
                            })
                            .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.ERROR, err.getMessage())))));
        else
            badRequest(request);
    }

    @Put("/files/user/:userid/workspace/copy/cloud")
    @ApiDoc("Copy a file from ENT workspace to cloud")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void copyToCloud(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        List<String> listFiles = request.params().getAll(Field.ID);
        String parentId = request.params().get(Field.PARENTNAME);
        if (!listFiles.isEmpty())
            UserUtils.getUserInfos(eb, request, user ->
                    userService.getRequiredUserSession(provider, user.getUserId())
                            .compose(userSession -> documentsService.copyDocumentsFromWorkspaceToNC(provider, userSession, user, listFiles, parentId))
                            .onSuccess(res -> renderJson(request, res))
                            .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.ERROR, err.getMessage())))));
        else
            badRequest(request);
    }

    @Post("/files/user/:userid/create/folder")
    @ApiDoc("Create a folder in Nextcloud")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void createNewFolder(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        String path = request.params().get(Field.PATH);
        if (!path.isEmpty())
            UserUtils.getUserInfos(eb, request, user ->
                    userService.getRequiredUserSession(provider, user.getUserId())
                            .compose(userSession -> documentsService.createFolderNextcloud(provider, userSession, path))
                            .onSuccess(res -> {
                                renderJson(request, res);
                                eventHelper.onCreateResource(request, RESOURCE_FOLDER, provider);
                            })
                            .onFailure(err -> renderFailure(request, err, () -> renderError(request, new JsonObject().put(Field.ERROR, err.getMessage())))));
        else
            badRequest(request);
    }

    /**
     * Render a failed request: 401 {@code nextcloud.session.missing} when the user has no usable session on the
     * provider (an OAuth2 provider not linked yet, or whose link has expired), the given fallback otherwise.
     */
    private void renderFailure(HttpServerRequest request, Throwable err, Runnable fallback) {
        if (err instanceof SessionMissingException) {
            renderJson(request, new JsonObject().put(Field.ERROR, SessionMissingException.CODE), 401);
        } else {
            fallback.run();
        }
    }

    private void initializeEventBusConsumers() {
        eventBus.consumer(BUS_ADDRESS, this::onBusMessage);
    }

    private void onBusMessage(Message<JsonObject> message) {
        String action = message.body().getString(Field.ACTION, "");
        if (COPY_FROM_STORAGE_ACTION.equals(action)) {
            copyFromStorage(message);
        } else {
            message.fail(400, "Unknown action: " + action);
        }
    }

    /**
     * Copy files of the ENT storage into the Nextcloud of a user. The calling module must have checked
     * that this user can access these files.
     * Body: { userId, host, providerId (optional, host's default provider when absent), path (optional),
     * files: [{ fileId, metadata: { filename, content-type, size } }] }
     */
    private void copyFromStorage(Message<JsonObject> message) {
        JsonObject body = message.body();
        String userId = body.getString(Field.USERID_CAPS);
        String host = body.getString(Field.HOST);
        List<Attachment> files = body.getJsonArray(Field.FILES, new JsonArray()).stream()
                .filter(JsonObject.class::isInstance)
                .map(JsonObject.class::cast)
                .map(file -> new Attachment(file.getString(Field.FILEID), new Metadata(file.getJsonObject(Field.METADATA, new JsonObject()))))
                .collect(Collectors.toList());
        boolean hasInvalidFile = files.stream()
                .anyMatch(file -> file.id() == null || !StringHelper.isValidFileName(file.metadata().filename()));
        if (userId == null || host == null || files.isEmpty() || hasInvalidFile) {
            message.fail(400, "userId, host and files with a fileId and a valid metadata.filename are required");
            return;
        }
        String path = body.getString(Field.PATH);
        if (!StringHelper.isInsideUserRoot(path)) {
            message.fail(400, PATH_INVALID);
            return;
        }

        final NextcloudConfig provider = providerRegistry.resolve(host, body.getString(Field.PROVIDERID_CAMEL)).orElse(null);
        if (provider == null) {
            message.fail(404, ProviderRequestHelper.PROVIDER_UNKNOWN);
            return;
        }

        userService.getRequiredUserSession(provider, userId)
                .onFailure(err -> message.fail(err instanceof SessionMissingException ? 401 : 500,
                        err instanceof SessionMissingException ? SessionMissingException.CODE : err.getMessage()))
                .onSuccess(userSession -> {
                    documentsService.copyStorageFilesToNC(provider, userSession, files, path)
                            .onSuccess(results -> message.reply(new JsonObject()
                                    .put(Field.STATUS, Field.OK_LOWER)
                                    .put(Field.DATA, results)))
                            .onFailure(err -> message.fail(500, err.getMessage()));
                });
    }
}
