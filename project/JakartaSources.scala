import sbt.*

/** Generates the `jakarta.servlet` (Servlet 5+, Jakarta EE 9 and later) variant of the servlet-based sources of a
  * module, so the same source serves both `javax.servlet` and `jakarta.servlet` containers. Every file that uses the
  * servlet API is copied into nested `servlet.jakarta` packages, with the servlet API and Jetty's ee8 environment
  * replaced by their Jakarta counterparts. A file at the generated path in one of `ownDirs` replaces the generated one,
  * for code that differs between the environments.
  */
object JakartaSources {
  private val UsesServlets = """javax\.servlet|jetty\.ee8|RestServlet|OpenApiServlet|ServletBasedRestApiTest""".r
  private val SubPackages = Seq("servlet", "jakarta")

  def generate(sourceDirs: Seq[File], ownDirs: Seq[File], outDir: File): Seq[File] = {
    val root = outDir / "jakarta"
    IO.delete(root) // nothing may remain of a source that was deleted, renamed or replaced
    for {
      dir <- sourceDirs if dir.exists
      (file, path) <- Path.selectSubpaths(dir, "*.scala").toSeq
      source = IO.read(file)
      if UsesServlets.findFirstIn(source).isDefined
      target = jakartaPath(path)
      if !ownDirs.exists(own => new File(own, target).exists)
    } yield {
      val out = new File(root, target)
      IO.write(out, rewrite(source, file))
      out
    }
  }

  // the path matching the package of the generated file
  private def jakartaPath(path: String): String = {
    val file = new File(path)
    new File(SubPackages.foldLeft(file.getParentFile)(new File(_, _)), file.getName).getPath
  }

  private def rewrite(source: String, file: File): String = {
    val lines = source
      .replace("\"javax.servlet", "\"jakarta.servlet") // names of request attributes
      // `_root_`, because inside the nested `jakarta` package a bare `jakarta` would refer to that package
      .replace("javax.servlet", "_root_.jakarta.servlet")
      .replace("org.eclipse.jetty.ee8", "org.eclipse.jetty.ee10")
      .replace("io.udash.rest.RestServlet", "io.udash.rest.servlet.jakarta.RestServlet")
      .linesIterator
      .toVector
    val packageClauses =
      lines.takeWhile(line => line.startsWith("package ") || line.trim.isEmpty).lastIndexWhere(_.startsWith("package "))
    require(packageClauses >= 0, s"$file does not start with a package clause")
    val (header, body) = lines.splitAt(packageClauses + 1)
    (header ++ SubPackages.map("package " + _) ++ body).mkString("", "\n", "\n")
  }
}
