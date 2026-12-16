package io.udash
package rest
package servlet
package jakarta

import org.eclipse.jetty.ee10.servlet.{ErrorHandler, ServletChannelState, ServletContextHandler, ServletContextRequest}
import org.eclipse.jetty.server.{Request, Response}
import org.eclipse.jetty.util.Callback

import _root_.jakarta.servlet.ServletRequest

/** Jetty ee10 version of rest's JettyTestSupport, used by the tests generated from rest's */
object JettyTestSupport {

  /** Whether the container refuses to give the servlet path of a request with an encoded "/" in it, as Servlet 6 does
    */
  final val RejectsAmbiguousServletPath = true

  /** Tells whether Jetty is still dispatching the request, that is the servlet has not returned from `service` yet */
  def dispatching(request: ServletRequest): () => Boolean = {
    val state = ServletContextRequest.getServletContextRequest(request).getServletRequestState
    () => state.getState == ServletChannelState.State.HANDLING
  }

  /** Reports every error page the context renders */
  def onErrorPage(context: ServletContextHandler)(report: String => Unit): Unit =
    context.setErrorHandler(new ErrorHandler {
      override def handle(request: Request, response: Response, callback: Callback): Boolean = {
        report(s"ERROR ${Request.getPathInContext(request)} -> ${response.getStatus}")
        super.handle(request, response, callback)
      }
    })
}
