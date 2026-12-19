package com.project.volunteer.kc.authenticator

import com.project.volunteer.kc.repository.BackendRepository
import com.project.volunteer.kc.repository.CommonModels.Companion.FormAttributes
import org.keycloak.authentication.AuthenticationFlowContext
import org.keycloak.authentication.AuthenticationFlowError
import org.keycloak.authentication.Authenticator
import org.keycloak.authentication.authenticators.browser.AbstractUsernameFormAuthenticator
import org.keycloak.models.KeycloakSession
import org.keycloak.models.RealmModel
import org.keycloak.models.UserModel
import org.keycloak.models.utils.KeycloakModelUtils

private const val LOGIN_FORM_TPL = "volunteer_login.ftl"
private const val LOGIN_TOKEN_PARAM = "login_token"

class LoginFormAuthenticator(
  private val repository: BackendRepository
) : AbstractUsernameFormAuthenticator(), Authenticator {

  override fun authenticate(context: AuthenticationFlowContext) {
    val loginToken = context.httpRequest.uri.queryParameters.getFirst(LOGIN_TOKEN_PARAM)
    if (!loginToken.isNullOrBlank()) {
      val backendUser = repository.consumeLoginToken(loginToken)
      if (backendUser != null && backendUser.isLoginAllowed()) {
        val userModel = KeycloakModelUtils.findUserByNameOrEmail(
          context.session,
          context.realm,
          backendUser.email
        )
        if (userModel != null && userModel.isEnabled) {
          context.clearUser()
          context.authenticationSession.setAuthNote(FormAttributes.USERNAME.value, backendUser.email)
          context.user = userModel
          context.success()
          return
        }
      }
    }
    context.challenge(context.form().createForm(LOGIN_FORM_TPL))
  }

  override fun action(context: AuthenticationFlowContext) {
    val formData = context.httpRequest.decodedFormParameters
    val username = formData.getFirst(FormAttributes.USERNAME.value)

    context.authenticationSession.setAuthNote(FormAttributes.USERNAME.value, username)

    if (!validateUserAndPassword(context, formData)) {
      context.failureChallenge(
        AuthenticationFlowError.INVALID_CREDENTIALS,
        context.form()
          .setAttribute(FormAttributes.USERNAME.value, username)
          .createForm(LOGIN_FORM_TPL)
      )
      return
    }
    context.clearUser()
    context.user = KeycloakModelUtils.findUserByNameOrEmail(context.session, context.realm, username)
    context.success()
  }

  override fun requiresUser(): Boolean {
    return false
  }

  override fun configuredFor(
    session: KeycloakSession?,
    realm: RealmModel?,
    user: UserModel?
  ): Boolean {
    return false
  }

  override fun setRequiredActions(
    session: KeycloakSession?,
    realm: RealmModel?,
    user: UserModel?
  ) {
  }

  override fun close() {
  }

}
