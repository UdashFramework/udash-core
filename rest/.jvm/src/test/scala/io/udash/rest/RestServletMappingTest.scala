package io.udash
package rest

import io.udash.rest.raw.{HttpBody, IMapping, RawRest, RestResponse}
import io.udash.testing.UdashSharedTest
import monix.eval.Task
import monix.execution.Scheduler
import org.eclipse.jetty.ee8.servlet.{ServletContextHandler, ServletHolder}
import org.eclipse.jetty.server.Server

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}

class RestServletMappingTest extends UdashSharedTest with UsesHttpServer {
  private implicit val scheduler: Scheduler = Scheduler.global
  private val client = HttpClient.newHttpClient()

  // answers with the path segments the servlet read, separated by "|"
  private val echoPath: RawRest.HandleRequestWithStreaming = request =>
    Task.now(RestResponse(200, IMapping.empty, HttpBody.plain(request.parameters.path.map(_.value).mkString("|"))))

  protected def setupServer(server: Server): Unit = {
    val handler = new ServletContextHandler()
    handler.setContextPath("/ctx")
    handler.addServlet(new ServletHolder(new RestServlet(echoPath)), "/api/*")
    handler.addServlet(new ServletHolder(new RestServlet(echoPath)), "/exact")
    handler.addServlet(new ServletHolder(new RestServlet(echoPath)), "/")
    server.setHandler(handler)
  }

  private def get(path: String): (Int, String) = {
    val response = client.send(
      HttpRequest.newBuilder(URI.create(s"$baseUrl$path")).build(),
      HttpResponse.BodyHandlers.ofString(),
    )
    (response.statusCode, response.body)
  }

  "RestServlet" should {
    "pass on the path after a prefix mapping, keeping an encoded slash in its segment" in {
      get("/ctx/api/a%2Fb/c") shouldBe (200, "a/b|c")
    }
    "pass on an empty path for an exact mapping" in {
      get("/ctx/exact") shouldBe (200, "")
    }
    "answer a path the container gives no servlet path for with a bad request, not a server error" in {
      val (status, _) = get("/ctx/a%2Fb")
      status shouldBe (if (JettyTestSupport.RejectsAmbiguousServletPath) 400 else 200)
    }
  }
}
