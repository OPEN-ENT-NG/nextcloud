package fr.openent.nextcloud.service;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.helper.Attachment;
import fr.openent.nextcloud.model.UserNextcloud;
import io.vertx.core.AsyncResult;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.client.HttpResponse;
import org.entcore.common.user.UserInfos;

import java.util.List;

public interface DocumentsService {

    /**
     * List files/folder
     *
     * @param provider Nextcloud provider
     * @param userSession   User Session {@link UserNextcloud.TokenProvider}
     * @param path          path of nextcloud's user
     * @return  Future List of folder/list {@link JsonArray}
     */
    Future<JsonArray> listFiles(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, String path);

    /**
     * Call the list API with specified handler
     *
     * @param provider Nextcloud provider
     * @param userSession   User Session {@link UserNextcloud.TokenProvider}
     * @param path          path of nextcloud's user
     * @param handler       Specified handler
     * @return
     */
    void parameterizedListFiles(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, String path, Handler<AsyncResult<HttpResponse<String>>> handler);

    /**
     * get/download file
     *
     * @param provider Nextcloud provider
     * @param userSession   User Session {@link UserNextcloud.TokenProvider}
     * @param path          path of nextcloud's user
     * @return  Future containing Buffer of file {@link Buffer}
     */
    Future<HttpResponse<Buffer>> getFile(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, String path);

    /**
     * download folder as a zip archive, built locally from individual WebDAV downloads (see
     * DefaultDocumentsService#addToZip): Nextcloud's own ajax/download.php zip endpoint doesn't
     * authenticate via the Bearer/Basic tokens this backend uses, so it can't be proxied directly.
     *
     * @param provider Nextcloud provider
     * @param userSession   User Session {@link UserNextcloud.TokenProvider}
     * @param path          folder path of nextcloud's user
     * @return  Future containing the zip archive {@link Buffer}
     */
    Future<Buffer> getFolder(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, String path);

    /**
     * download multiple files and/or folders as a single zip archive, built locally the same way as
     * getFolder (see DefaultDocumentsService#addToZip).
     *
     * @param provider Nextcloud provider
     * @param userSession       User Session {@link UserNextcloud.TokenProvider}
     * @param path              path of nextcloud's user
     * @param files             List of wanted file to download
     * @return  Future containing the zip archive {@link Buffer}
     */
    Future<Buffer> getFiles(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, String path, List<String> files);

    /**
     * Move Document
     *
     * @param provider Nextcloud provider
     * @param userSession       User Session {@link UserNextcloud.TokenProvider}
     * @param path              path of nextcloud's user wanted to move
     * @param destPath          destination path
     * @return  Future JsonObject response of move document
     */
    Future<JsonObject> moveDocument(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, String path, String destPath);

    /**
     * method that list files in trash
     * 
     * @param provider        Nextcloud provider
     * @param userSession User Session {@link UserNextcloud.TokenProvider}
     */
    Future<JsonArray> listTrash(NextcloudConfig provider, UserNextcloud.TokenProvider userSession);

    /**
     * method that delete trash
     * @param provider Nextcloud provider
     * @param   userSession     User Session {@link UserNextcloud.TokenProvider}
     */
    Future<Void> deleteTrash(NextcloudConfig provider, UserNextcloud.TokenProvider userSession);


        /**
         * delete documents
         *
         * @param provider Nextcloud provider
         * @param userSession   User Session {@link UserNextcloud.TokenProvider}
         * @param paths         list of paths / documents to delete
         */
    Future<JsonObject> deleteDocuments(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, List<String> paths);

    /**
     * delete documents from trashbin
     * 
     * @param provider        Nextcloud provider
     * @param userSession User Session {@link UserNextcloud.TokenProvider}
     * @param paths       list of paths / documents to delete from trashbin
     * @return
     */
    Future<JsonObject> deleteDocumentsFromTrashbin(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, List<String> paths);

    /**
     * Restore documents from trash
     * 
     * @param provider        Nextcloud provider
     * @param userSession User Session {@link UserNextcloud.TokenProvider}
     * @param paths       list of paths / documents to restore
     * @return
     */
    Future<Void> restoreDocuments(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, List<String> paths);

    /**
     * upload file
     *  @param provider Nextcloud provider
     *  @param user              User session token
     *  @param file              Data about the file to upload
     *  @param path              Path where files will be uploaded on the nextcloud
     *  @param deleteFromStorage Delete file from local storage
     */
    Future<JsonObject> uploadFile(NextcloudConfig provider, UserNextcloud.TokenProvider user, Attachment file, String path,  Boolean deleteFromStorage);

    /**
     * Copy files of the ENT storage to Nextcloud, keeping them in the storage
     * @param provider          Nextcloud provider
     * @param userSession   User session
     * @param files         Files of the ENT storage to copy
     * @param path          Path of the destination folder in Nextcloud, root when null or empty
     * @return              Future JsonArray with the status of each copy
     */
    Future<JsonArray> copyStorageFilesToNC(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, List<Attachment> files, String path);

    /**
     * upload files
     *  @param provider Nextcloud provider
     *  @param userSession      User session
     *  @param files            List of files to upload
     *  @param path             Final path on Nextcloud
     *  @return                 Future of uploaded files
     */
    Future<JsonArray> uploadFiles(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, List<Attachment> files, String path);

    Future<JsonArray> uploadStreamedMultipleFiles(NextcloudConfig provider, String headerCount, HttpServerRequest request, UserNextcloud.TokenProvider user, Vertx vertx);

    /**
     * Copy all the files listed in the filesPath from nextcloud to local.
     * @param provider Nextcloud provider
     * @param userSession       User session
     * @param user              User infos
     * @param filesPath         Path of all the files to move
     * @param parentId          Identifier of the previous folder if moving in a folder
     * @param application       Application the documents are added from
     * @param protectedContent  Whether the documents go to the documents added from applications
     * @return                  Future list of JsonObject with infos about every file copied
     */
    Future<List<JsonObject>> copyDocumentToWorkspace(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, UserInfos user,
                                                     List<String> filesPath, String parentId, String application,
                                                     boolean protectedContent);

    /**
     * Move all the files listed in the filesPath from nextcloud to local.
     * @param provider Nextcloud provider
     * @param userSession       User session
     * @param user              User infos
     * @param filesPath         Path of all the files to move
     * @param parentId          Identifier of the previous folder if moving in a folder
     * @return                  Future list of JsonObject with infos about every file moved
     */
    Future<List<JsonObject>> moveDocumentToWorkspace(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, UserInfos user, List<String> filesPath, String parentId);

    /**
     * Move all the documents listed in id idList from workspace to Nextcloud
     * @param provider Nextcloud provider
     * @param userSession   User session
     * @param user          User infos
     * @param idList        Identifier of all the documents to move
     * @param parentName    Name of the parent folder in nextcloud
     * @return              Future Json with all the status infos about the move.
     */
    Future<JsonObject> moveDocumentsFromWorkspaceToNC(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, UserInfos user, List<String> idList, String parentName);

    /**
     * Copy all the documents listed in id idList from workspace to Nextcloud
     * @param provider Nextcloud provider
     * @param userSession   User session
     * @param user          User infos
     * @param idList        Identifier of all the documents to move
     * @param parentName    Name of the parent folder in nextcloud
     * @return              Future Json with all the status infos about the copy.
     */
    Future<JsonObject> copyDocumentsFromWorkspaceToNC(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, UserInfos user, List<String> idList, String parentName);

    /**
     * Create a new folder in the Nextcloud space
     * @param provider Nextcloud provider
     * @param userSession   User session
     * @param path          Path of the new folder in Nextcloud
     * @return              Future JsonObject with the status of the creation
     */
    Future<JsonObject> createFolderNextcloud(NextcloudConfig provider, UserNextcloud.TokenProvider userSession, String path);

}
