package fr.openent.nextcloud.model;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class UserNextcloudTest {

    @Test
    public void webdavUserIdIsEntUserIdWithAppPassword() {
        UserNextcloud.TokenProvider session = new UserNextcloud.TokenProvider()
                .setUserId("entUserId")
                .setToken("appPassword")
                .setOauthUserId("nuage.login");

        assertEquals("entUserId", session.webdavUserId());
    }

    @Test
    public void webdavUserIdIsOAuthLoginWithAccessToken() {
        UserNextcloud.TokenProvider session = new UserNextcloud.TokenProvider()
                .setUserId("entUserId")
                .setToken("appPassword")
                .setAccessToken("accessToken")
                .setOauthUserId("nuage.login");

        assertEquals("nuage.login", session.webdavUserId());
    }

    @Test
    public void webdavUserIdFallsBackToEntUserIdWithoutOAuthLogin() {
        UserNextcloud.TokenProvider session = new UserNextcloud.TokenProvider()
                .setUserId("entUserId")
                .setAccessToken("accessToken");

        assertEquals("entUserId", session.webdavUserId());
    }
}
