package io.udash
package rest

import org.eclipse.jetty.ee8.nested.{ErrorHandler, HttpChannelState, Request as JettyRequest}
import org.eclipse.jetty.ee8.servlet.ServletContextHandler

import javax.servlet.ServletRequest
import javax.servlet.http.{HttpServletRequest, HttpServletResponse}

/** Jetty internals that servlet tests hook into. They differ between Jetty's servlet environments, so rest-jakarta has
  * its own version for Jetty ee10.
  */
object JettyTestSupport {

  /** Whether the container refuses to give the servlet path of a request with an encoded "/" in it, as Servlet 6 does
    */
  final val RejectsAmbiguousServletPath = false

  /** Tells whether Jetty is still dispatching the request, that is the servlet has not returned from `service` yet */
  def dispatching(request: ServletRequest): () => Boolean = {
    val state = JettyRequest.getBaseRequest(request).getHttpChannelState
    () => state.getState == HttpChannelState.State.HANDLING
  }

  /** Reports every error page the context renders */
  def onErrorPage(context: ServletContextHandler)(report: String => Unit): Unit =
    context.setErrorHandler(new ErrorHandler {
      override def handle(
        target: String,
        baseRequest: JettyRequest,
        request: HttpServletRequest,
        response: HttpServletResponse,
      ): Unit = {
        report(s"${request.getDispatcherType} $target -> ${response.getStatus}")
        super.handle(target, baseRequest, request, response)
      }
    })
}
