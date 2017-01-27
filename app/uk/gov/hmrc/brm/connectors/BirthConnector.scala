/*
 * Copyright 2017 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.brm.connectors

import java.net.SocketTimeoutException

import uk.co.bigbeeconsultants.http.header.Headers
import uk.co.bigbeeconsultants.http.response.Response
import uk.co.bigbeeconsultants.http.{HttpClient, _}
import uk.gov.hmrc.brm.config.GROConnectorConfiguration
import uk.gov.hmrc.brm.connectors.ConnectorTypes.{AccessToken, Attempts}
import uk.gov.hmrc.brm.metrics.BRMMetrics
import uk.gov.hmrc.brm.tls.HttpClientFactory
import uk.gov.hmrc.brm.utils.BrmLogger._
import uk.gov.hmrc.play.config.ServicesConfig
import uk.gov.hmrc.play.http._

import scala.annotation.tailrec
import scala.concurrent.Future
import scala.util.{Failure, Success, Try}

/**
  * GROEnglandAndWalesConnector
  */

object GROEnglandAndWalesConnector extends BirthConnector {
  override val http = HttpClientFactory.apply()
  override val authenticator = Authenticator.apply()
  override val delayTime = GROConnectorConfiguration.delayAttemptInMilliseconds
  override val delayAttempts = GROConnectorConfiguration.delayAttempts
  override val version = GROConnectorConfiguration.version
  override val endpoint = s"${GROConnectorConfiguration.serviceUrl}/api/$version/events/birth"
  override val username = GROConnectorConfiguration.username
  override val encoder = Encoder
}

trait BirthConnector extends ServicesConfig {

  private val CLASS_NAME: String = this.getClass.getCanonicalName

  protected val version: String
  protected val endpoint: String
  protected val username: String
  protected val http: HttpClient
  protected val encoder: Encoder
  protected val delayTime: Int
  protected val delayAttempts: Int

  val authenticator: Authenticator

  protected val extractJson: PartialFunction[Response, BirthResponse] = {
    case response: Response => ResponseParser.parse(response)
  }

  private def groHeaderCarrier(token: String) = {
    Map(
      "Authorization" -> s"Bearer $token",
      "X-Auth-Downstream-Username" -> username)
  }

  private def buildEndpoint[A](d: A) = d match {
    case a: String => s"$endpoint/$a"
    case b: Map[String, String] => endpoint + "?" + encoder.encode(b)
  }

  private[BirthConnector] def callEndpoint[A](data: A, token: AccessToken, attempts: Attempts, countKey: String, timerKey: String, method: String)
                                             (implicit metrics: BRMMetrics): (BirthResponse, Attempts) = {
    val headers = groHeaderCarrier(token)
    metrics.requestCount(countKey) // increment request counter
    val url = buildEndpoint(data)

    debug(CLASS_NAME, "callEndpoint", s"$method: $url headers: $headers")
    info(CLASS_NAME, "callEndpoint", s"$method: $endpoint, attempt $attempts")

    val startTime = metrics.startTimer()
    val response = http.get(url, Headers.apply(headers))
    metrics.endTimer(startTime, timerKey)

    ResponseHandler.handle(response, attempts)(extractJson, metrics)
  }

  /**
    * if the failure is caused due to a SocketTimeoutException then retry
    */
  @tailrec
  private def requestHelper[A](attempts: Attempts, reference: A, token: AccessToken, countKey: String, timerKey: String, method: String)
                              (implicit metrics: BRMMetrics): BirthResponse = {
    Try(callEndpoint(reference, token, attempts, countKey, timerKey, method)) match {
      case Success((response, _)) => response
      case Failure(exception) =>
        exception match {
          case e: SocketTimeoutException =>
            if (attempts < delayAttempts) {
              ErrorHandler.wait(delayTime)
              requestHelper(attempts + 1, reference, token, countKey, timerKey, method)
            } else {
              ErrorHandler.error(exception.getMessage)
            }
          case e: Exception =>
            ErrorHandler.error(exception.getMessage)
        }
    }
  }

  private def getToken(handler: AccessToken => BirthResponse)(implicit hc: HeaderCarrier, metrics: BRMMetrics) = {
    authenticator.token() match {
      case BirthAccessTokenResponse(token) =>
        handler(token)
      case error@BirthErrorResponse(e) =>
        error
    }
  }

  def get(reference: String)(implicit hc: HeaderCarrier, metrics: BRMMetrics): Future[BirthResponse] = {
    val json = getToken {
      token =>
        requestHelper(1: Attempts, reference, token, "request", "reference-match-timer", "getChildByReference")
    }
    Future.successful(json)
  }

  def get(forenames: String, lastName: String, dateOfBirth: String)(implicit hc: HeaderCarrier, metrics: BRMMetrics): Future[BirthResponse] = {
    val json = getToken {
      token =>
        val details = Map("forenames" -> forenames, "lastname" -> lastName, "dateofbirth" -> dateOfBirth)
        requestHelper(1: Attempts, details, token, "details-request", "details-match-timer", "getChildByDetails")
    }
    Future.successful(json)
  }

}
