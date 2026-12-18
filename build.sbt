import com.typesafe.tools.mima.core.*
import org.openqa.selenium.Capabilities
import org.openqa.selenium.firefox.{FirefoxDriverLogLevel, FirefoxOptions}
import org.scalajs.jsdependencies.sbtplugin.JSModuleID
import org.scalajs.jsenv.jsdomnodejs.JSDOMNodeJSEnv
import org.scalajs.jsenv.selenium.SeleniumJSEnv
import pl.project13.scala.sbt.JmhPlugin

name := "udash"

Global / excludeLintKeys ++= Set(ideOutputDirectory, ideSkipProject)

inThisBuild(
  Seq(
    organization := "io.udash",
    resolvers += Resolver.defaultLocal,
    homepage := Some(url("https://udash.io")),
    licenses := Seq(License.Apache2),
    scmInfo := Some(
      ScmInfo(
        browseUrl = url("https://github.com/UdashFramework/udash-core"),
        connection = "scm:git:git@github.com:UdashFramework/udash-core.git",
        devConnection = Some("scm:git:git@github.com:UdashFramework/udash-core.git"),
      )
    ),
    developers := List(
      Developer("ddworak", "Dawid Dworak", "d.dworak@avsystem.com", url("https://github.com/ddworak"))
    ),
    scalaVersion := Dependencies.versionOfScala,

    githubWorkflowTargetTags ++= Seq("v*"),
    githubWorkflowArtifactUpload := false,
    githubWorkflowJavaVersions := Seq(JavaSpec.temurin("17"), JavaSpec.temurin("21"), JavaSpec.temurin("25")),
    githubWorkflowBuildPreamble ++= Seq(
      WorkflowStep.Use(
        ref = UseRef.Public("actions", "setup-node", "v4"),
        name = Some("Setup Node.js"),
      ),
      WorkflowStep.Run(
        commands = List("npm install"),
        name = Some("Install npm dependencies"),
      ),
    ),
    githubWorkflowPublishTargetBranches := Seq(RefPredicate.StartsWith(Ref.Tag("v"))),
    githubWorkflowEnv += "JAVA_OPTS" -> "-Dfile.encoding=UTF-8 -Xmx4G",
    githubWorkflowBuildMatrixFailFast := Some(false),
    githubWorkflowBuildMatrixAdditions += "command" -> List("udash-jvm/test", "udash-js/test", "guide-selenium/test"),
    githubWorkflowBuild := Seq(
      WorkflowStep.Sbt(
        commands = List("${{ matrix.command }}"),
        name = Some("Run tests"),
      )
    ),
    // MiMa only compares bytecode — result is JDK-agnostic, so we run it in a dedicated
    // single-JDK job instead of multiplying the work across the build matrix.
    githubWorkflowAddedJobs += WorkflowJob(
      id = "mima",
      name = "Binary Compatibility Check",
      scalas = List(Dependencies.versionOfScala),
      javas = List(JavaSpec.temurin("21")),
      steps = githubWorkflowJobSetup.value.toList :+ WorkflowStep.Sbt(
        List("mimaReportBinaryIssues"),
        name = Some("Check binary compatibility"),
      ),
    ),
    githubWorkflowPublish := Seq(
      WorkflowStep.Sbt(
        List("ci-release"),
        env = Map(
          "PGP_PASSPHRASE" -> "${{ secrets.PGP_PASSPHRASE }}",
          "PGP_SECRET" -> "${{ secrets.PGP_SECRET }}",
          "SONATYPE_PASSWORD" -> "${{ secrets.SONATYPE_PASSWORD }}",
          "SONATYPE_USERNAME" -> "${{ secrets.SONATYPE_USERNAME }}",
        ),
      )
    ),
  )
)

val forIdeaImport = System.getProperty("idea.managed", "false").toBoolean && System.getProperty("idea.runid") == null
val CompileAndTest = "test->test;compile->compile"

val previousCompatibleVersions: Set[String] = Set("0.23.0")

// REST metadata is materialized by macros through its constructors, so the case classes' copy and apply aren't API
val restMetadataMimaFilters = Seq(
  ProblemFilters.exclude[DirectMissingMethodProblem]("io.udash.rest.raw.PrefixMetadata.apply"),
  ProblemFilters.exclude[DirectMissingMethodProblem]("io.udash.rest.raw.PrefixMetadata.copy"),
  ProblemFilters.exclude[DirectMissingMethodProblem]("io.udash.rest.raw.HttpMethodMetadata.apply"),
  ProblemFilters.exclude[DirectMissingMethodProblem]("io.udash.rest.raw.HttpMethodMetadata.copy"),
)

// Settings for JS tests run in browser
val browserCapabilities: Capabilities =
  // requires gecko driver, see https://github.com/mozilla/geckodriver
  new FirefoxOptions().setHeadless(true).setLogLevel(FirefoxDriverLogLevel.WARN)

val commonSettings = Seq(
  scalacOptions ++= Seq(
    "-feature",
    "-deprecation",
    "-unchecked",
    "-language:implicitConversions",
    "-language:existentials",
    "-language:dynamics",
    "-language:postfixOps",
    "-language:higherKinds",
    "-language:experimental.macros",
    "-Xfatal-warnings",
    "-Xlint:_,-missing-interpolator,-unused",
    "-Xsource:3",
    "-Yrangepos",
    "-Ybackend-parallelism",
    "8",
    "-Ycache-plugin-class-loader:last-modified",
    "-Ycache-macro-class-loader:last-modified",
    "-Xnon-strict-patmat-analysis",
    "-Xlint:-strict-unsealed-patmat",
  ),
  moduleName := "udash-" + moduleName.value,
  Compile / doc / sources := Seq.empty,
  Compile / ideOutputDirectory := Some(target.value.getParentFile / "out/production"),
  Test / ideOutputDirectory := Some(target.value.getParentFile / "out/test"),
  libraryDependencies ++= Dependencies.compilerPlugins.value,
  libraryDependencies ++= Dependencies.commonTestDeps.value,
  pomIncludeRepository := { _ => false },
  mimaPreviousArtifacts := previousCompatibleVersions.map(v => organization.value %%% moduleName.value % v),
)

val commonJsSettings = commonSettings ++ Seq(
  Test / scalaJSStage := FastOptStage,
  Test / scalaJSUseMainModuleInitializer := false,
  Test / jsEnv := new JSDOMNodeJSEnv,
  // Keep Closure Compiler enabled after the Scala.js 1.21+ upgrade (default flipped to OFF in 1.21)
  scalaJSLinkerConfig ~= (_.withClosureCompiler(true)),
  scalacOptions += {
    val localDir = (ThisBuild / baseDirectory).value.toURI.toString
    val githubDir = "https://raw.githubusercontent.com/UdashFramework/udash-core"
    s"-P:scalajs:mapSourceURI:$localDir->$githubDir/v${version.value}/"
  },
  libraryDependencies ++= Dependencies.commonJsTestDeps.value,
)

val testInBrowser = Seq(
  Test / parallelExecution := false,
  Test / jsEnv := new SeleniumJSEnv(browserCapabilities),
)

val noPublishSettings = Seq(
  publish / skip := true,
  Compile / packageDoc / mappings := Seq.empty,
  mimaPreviousArtifacts := Set.empty,
  mimaReportBinaryIssues := {},
)

val aggregateProjectSettings = noPublishSettings ++ Seq(
  ideSkipProject := true,
  crossScalaVersions := Nil,
)

def sourceDirsSettings(baseMapper: File => File) = {
  def mkSourceDirs(base: File, scalaBinary: String, conf: String): Seq[File] = Seq(
    base / "src" / conf / "scala",
    base / "src" / conf / s"scala-$scalaBinary",
    base / "src" / conf / "java",
  )

  def mkResourceDirs(base: File, conf: String): Seq[File] = Seq(
    base / "src" / conf / "resources"
  )
  Seq(
    Compile / unmanagedSourceDirectories ++=
      mkSourceDirs(baseMapper(baseDirectory.value), scalaBinaryVersion.value, "main"),
    Compile / unmanagedResourceDirectories ++= mkResourceDirs(baseMapper(baseDirectory.value), "main"),
    Test / unmanagedSourceDirectories ++= mkSourceDirs(baseMapper(baseDirectory.value), scalaBinaryVersion.value, "test"),
    Test / unmanagedResourceDirectories ++= mkResourceDirs(baseMapper(baseDirectory.value), "test"),
  )
}

def jvmProject(proj: Project): Project =
  proj.settings(
    commonSettings,
    sourceDirsSettings(_ / ".jvm"),
  )

def jsProject(proj: Project): Project =
  proj.in(proj.base / ".js").enablePlugins(ScalaJSPlugin, JSDependenciesPlugin).settings(commonJsSettings)

def jsProjectFor(jsProj: Project, jvmProj: Project): Project =
  jsProj
    .in(jvmProj.base / ".js")
    .enablePlugins(ScalaJSPlugin, JSDependenciesPlugin)
    .configure(p => if (forIdeaImport) p.dependsOn(jvmProj) else p)
    .settings(
      commonJsSettings,

      moduleName := (jvmProj / moduleName).value,
      sourceDirsSettings(_.getParentFile),

      // workaround for some cross-compilation problems in IntelliJ
      libraryDependencies ++= (if (forIdeaImport) (jvmProj / libraryDependencies).value else Seq.empty),
    )

def frontendExecutable(
  proj: Project
)(
  staticsRoot: String,
  jsDeps: Def.Initialize[Seq[JSModuleID]],
  cssRenderer: Option[(Project, String)] = None,
  additionalAssetsDirectory: Def.Initialize[Task[Option[File]]] = Def.task(None),
) =
  proj
    .enablePlugins(ScalaJSPlugin, JSDependenciesPlugin, SbtWeb)
    .settings(commonJsSettings)
    .settings(
      noPublishSettings,
      crossScalaVersions := Seq(Dependencies.versionOfScala),

      jsDependencies ++= jsDeps.value,
      Compile / scalaJSUseMainModuleInitializer := true,

      // library CSS settings
      Assets / LessKeys.cleancss := true,
      Assets / LessKeys.compress := true,
      Assets / LessKeys.strictMath := true,
      Assets / LessKeys.verbose := true,
      Assets / LessKeys.less / includeFilter := "assets.less",
      Assets / LessKeys.less / resourceManaged := (Compile / target).value / staticsRoot / "assets" / "styles",

      // fastOptJS invokes less, which would fail without additional assets (e.g. prism.css)
      Assets / LessKeys.less := (Assets / LessKeys.less).dependsOn(Compile / copyAssets).value,

      Compile / copyAssets := {
        val udashStatics = target.value / staticsRoot
        val assets = udashStatics / "assets"
        additionalAssetsDirectory.value.foreach(IO.copyDirectory(_, assets))
        IO.copyDirectory(sourceDirectory.value / "main" / "assets", assets)
        IO.move(assets / "index.html", udashStatics / "index.html")
        IO.delete(assets / "assets.less")
        // copying font-awesome webfonts to a location required by font-awesome styles
        // (appropriate CSS file is inlined by less within UdashStatics/WebContent/guide/assets/styles/assets.min.css)
        IO.copyDirectory(
          (Assets / WebKeys.webJarsDirectory).value / WebKeys.webModulesLib.value / "font-awesome/webfonts",
          assets / "webfonts",
        )
      },
      // a font-awesome WebJar is required on the classpath to execute the copyAssets task
      Compile / copyAssets := (Compile / copyAssets).dependsOn(Assets / WebKeys.webJars).value,

      // Compiles CSS files and put them in the target directory
      compileCss := Def.taskDyn {
        cssRenderer
          .map { case (rendererProject, rendererClass) =>
            val dir = (Compile / target).value / staticsRoot / "styles"
            val path = dir.absolutePath
            dir.mkdirs()
            (rendererProject / Compile / runMain).toTask(s" $rendererClass $path false")
          }
          .getOrElse(Def.task(()))
      }.value,

      // Compiles JS files without full optimizations
      compileStatics := (Compile / fastOptJS / target).value / "UdashStatics",
      compileStatics := compileStatics.dependsOn(Compile / fastOptJS, Compile / compileCss).value,

      // Compiles JS files with full optimizations
      compileAndOptimizeStatics := (Compile / fullOptJS / target).value / "UdashStatics",
      compileAndOptimizeStatics :=
        compileAndOptimizeStatics
          .dependsOn(
            Compile / fullOptJS,
            Compile / copyAssets,
            Compile / compileCss,
          )
          .value,

      // force fullOpt dependencies generation after fastOpt deps generation
      Compile / packageMinifiedJSDependencies := (Compile / packageMinifiedJSDependencies)
        .dependsOn(Compile / packageJSDependencies)
        .value,

      // Target files for Scala.js plugin
      Compile / fastOptJS / artifactPath := (Compile / fastOptJS / target).value / staticsRoot / "scripts" /
        "frontend.js",
      Compile / fullOptJS / artifactPath := (Compile / fullOptJS / target).value / staticsRoot / "scripts" /
        "frontend.js",
      Compile / packageJSDependencies / artifactPath := (Compile / packageJSDependencies / target).value / staticsRoot /
        "scripts" / "frontend-deps.js",
      Compile / packageMinifiedJSDependencies / artifactPath :=
        (Compile / packageMinifiedJSDependencies / target).value / staticsRoot / "scripts" / "frontend-deps.js",
    )

lazy val udash = project
  .in(file("."))
  .aggregate(`udash-jvm`, `udash-js`, guide)
  .settings(
    aggregateProjectSettings,
    ideSkipProject := false,
  )

//for simplifying Travis build matrix and project dependencies
lazy val jvmLibraries =
  Seq[ProjectReference](macros, utils, core, rpc, rest, `rest-jakarta`, `rest-jetty`, i18n, auth, css)
lazy val `udash-jvm` = project.in(file(".jvm")).aggregate(jvmLibraries: _*).settings(aggregateProjectSettings)

lazy val jsLibraries = Seq[ProjectReference](
  macros,
  `utils-js`,
  `core-js`,
  `rpc-js`,
  `rest-js`,
  `i18n-js`,
  `auth-js`,
  `css-js`,
  bootstrap4,
)
lazy val `udash-js` = project.in(file(".js")).aggregate(jsLibraries: _*).settings(aggregateProjectSettings)

lazy val macros = project.settings(
  commonSettings,
  libraryDependencies ++= Dependencies.macroDeps.value,
  mimaPreviousArtifacts := Set.empty, // no need for MiMa checks
)

lazy val utils = jvmProject(project)
  .dependsOn(macros)
  .settings(
    libraryDependencies ++= Dependencies.utilsJvmDeps.value
  )

lazy val `utils-js` = jsProjectFor(project, utils)
  .dependsOn(macros)
  .settings(
    libraryDependencies ++= Dependencies.utilsSjsDeps.value
  )

lazy val core = jvmProject(project)
  .dependsOn(utils % CompileAndTest)
  .settings(
    libraryDependencies ++= Dependencies.coreJvmDeps.value
  )

lazy val `core-js` = jsProjectFor(project, core)
  .dependsOn(`utils-js` % CompileAndTest)
  .settings(
    testInBrowser,
    libraryDependencies ++= Dependencies.coreSjsDeps.value,
  )

lazy val rpc = jvmProject(project)
  .dependsOn(utils % CompileAndTest)
  .settings(
    libraryDependencies ++= Dependencies.rpcJvmDeps.value
  )

lazy val `rpc-js` = jsProjectFor(project, rpc)
  .dependsOn(`utils-js` % CompileAndTest)
  .settings(
    jsDependencies ++= Dependencies.rpcJsDeps.value
  )

lazy val rest = jvmProject(project)
  .dependsOn(utils % CompileAndTest)
  .settings(
    libraryDependencies ++= Dependencies.restJvmDeps.value,
    mimaBinaryIssueFilters ++= restMetadataMimaFilters,
  )

lazy val `rest-js` = jsProjectFor(project, rest)
  .dependsOn(`utils-js` % CompileAndTest)
  .settings(
    libraryDependencies ++= Dependencies.restSjsDeps.value,
    mimaBinaryIssueFilters ++= restMetadataMimaFilters,
  )

// the servlets live in rest's JVM-only sources; the shared ones only mention them in docs
def jvmSources(dirs: Seq[File], restBase: File): Seq[File] = dirs.filter(_.toPath.startsWith((restBase / ".jvm").toPath))

// RestServlet and OpenApiServlet on jakarta.servlet, generated from the javax.servlet sources of `rest`
lazy val `rest-jakarta` = jvmProject(project.in(file("rest/jakarta")))
  .dependsOn(rest % CompileAndTest)
  .settings(
    libraryDependencies ++= Dependencies.restJakartaDeps.value,
    mimaPreviousArtifacts := Set.empty, // no release has this module yet; set the first one that does
    // the generated sources only, so that the sources jar has them at their package paths
    Compile / managedSourceDirectories := Seq((Compile / sourceManaged).value / "jakarta"),
    Compile / sourceGenerators += Def.task {
      JakartaSources.generate(
        jvmSources((rest / Compile / unmanagedSourceDirectories).value, (rest / baseDirectory).value),
        (Compile / unmanagedSourceDirectories).value,
        (Compile / sourceManaged).value,
      )
    }.taskValue,
    // the generated sources only, so that the sources jar has them at their package paths
    Test / managedSourceDirectories := Seq((Test / sourceManaged).value / "jakarta"),
    Test / sourceGenerators += Def.task {
      JakartaSources.generate(
        jvmSources((rest / Test / unmanagedSourceDirectories).value, (rest / baseDirectory).value),
        (Test / unmanagedSourceDirectories).value,
        (Test / sourceManaged).value,
      )
    }.taskValue,
  )

lazy val `rest-jetty` = jvmProject(project.in(file("rest/jetty")))
  .dependsOn(rest % CompileAndTest)
  .settings(
    libraryDependencies ++= Dependencies.restJettyDeps.value
  )

lazy val i18n = jvmProject(project).dependsOn(core % CompileAndTest, rpc % CompileAndTest)

lazy val `i18n-js` = jsProjectFor(project, i18n).dependsOn(`core-js` % CompileAndTest, `rpc-js` % CompileAndTest)

lazy val auth = jvmProject(project).dependsOn(core % CompileAndTest, rpc)

lazy val `auth-js` = jsProjectFor(project, auth).dependsOn(`core-js` % CompileAndTest, `rpc-js`)

lazy val css = jvmProject(project)
  .dependsOn(core % CompileAndTest)
  .settings(
    libraryDependencies ++= Dependencies.cssJvmDeps.value
  )

lazy val `css-js` = jsProjectFor(project, css)
  .dependsOn(`core-js` % CompileAndTest)
  .settings(
    libraryDependencies ++= Dependencies.cssSjsDeps.value
  )

lazy val bootstrap4 = jsProject(project)
  .dependsOn(`core-js` % CompileAndTest, `css-js`, `i18n-js` % Test)
  .settings(
    testInBrowser,
    libraryDependencies ++= Dependencies.bootstrap4SjsDeps.value,
    jsDependencies ++= Dependencies.bootstrap4JsDeps.value,
  )

lazy val benchmarks = jsProject(project)
  .dependsOn(jsLibraries.map(p => p: ClasspathDep[ProjectReference]): _*)
  .settings(
    noPublishSettings,
    crossPaths := false,
    crossScalaVersions := Seq(Dependencies.versionOfScala),
    libraryDependencies ++= Dependencies.benchmarksSjsDeps.value,
    Compile / scalaJSUseMainModuleInitializer := true,
  )

// Custom SBT tasks
val copyAssets = taskKey[Unit]("Copies all assets to the target directory.")
val compileCss = taskKey[Unit]("Compiles CSS files.")
val compileStatics = taskKey[File](
  "Compiles JavaScript files and copies all assets to the target directory."
)
val compileAndOptimizeStatics = taskKey[File](
  "Compiles and optimizes JavaScript files and copies all assets to the target directory."
)

lazy val guide = project
  .in(file("guide"))
  .aggregate(
    `guide-shared`,
    `guide-shared-js`,
    `guide-backend`,
    `guide-commons`,
    `guide-homepage`,
    `guide-guide`,
    `guide-packager`,
    `guide-selenium`,
  )
  .settings(
    aggregateProjectSettings,
    ideSkipProject := true,
  )

lazy val `guide-shared` =
  jvmProject(project.in(file("guide/shared")))
    .dependsOn(jvmLibraries.map(p => p: ClasspathDep[ProjectReference]): _*)
    .settings(
      noPublishSettings,
      crossScalaVersions := Seq(Dependencies.versionOfScala),
    )

lazy val `guide-shared-js` =
  jsProjectFor(project, `guide-shared`)
    .dependsOn(jsLibraries.map(p => p: ClasspathDep[ProjectReference]): _*)
    .settings(
      noPublishSettings,
      crossScalaVersions := Seq(Dependencies.versionOfScala),
    )

lazy val `guide-backend` =
  jvmProject(project.in(file("guide/backend")))
    .dependsOn(`guide-shared`)
    .settings(
      noPublishSettings,
      crossScalaVersions := Seq(Dependencies.versionOfScala),
      libraryDependencies ++= Dependencies.backendDeps.value,
      Compile / mainClass := Some("io.udash.web.Launcher"),
    )

lazy val `guide-commons` =
  jsProject(project.in(file("guide/commons")))
    .enablePlugins(SbtWeb)
    .dependsOn(`guide-shared-js`)
    .settings(
      noPublishSettings,
      crossScalaVersions := Seq(Dependencies.versionOfScala),
      libraryDependencies ++= Dependencies.guideFrontendDeps.value,
    )
lazy val `guide-homepage` =
  frontendExecutable(jsProject(project.in(file("guide/homepage"))).dependsOn(`guide-commons`))(
    "UdashStatics/WebContent/homepage",
    Dependencies.homepageJsDeps,
    Some((`guide-backend`, "io.udash.web.styles.HomepageCssRenderer")),
    Def.task(Some((`guide-commons` / sourceDirectory).value / "main" / "assets")),
  )

lazy val `guide-guide` =
  frontendExecutable(jsProject(project.in(file("guide/guide"))).dependsOn(`guide-commons`))(
    "UdashStatics/WebContent/guide",
    Dependencies.guideJsDeps,
    Some((`guide-backend`, "io.udash.web.styles.GuideCssRenderer")),
    Def.task(Some((`guide-commons` / sourceDirectory).value / "main" / "assets")),
  )

lazy val `guide-packager` =
  project
    .in(file("guide/packager"))
    .dependsOn(`guide-backend`)
    .enablePlugins(JavaServerAppPackaging)
    .settings(
      noPublishSettings,
      commonSettings,
      crossScalaVersions := Seq(Dependencies.versionOfScala),

      normalizedName := "udash-guide",
      maintainer := "dawid.dworak@gmail.com",
      Compile / mainClass := (`guide-backend` / Compile / mainClass).value,

      // add homepage statics to the package
      Universal / mappings ++= {
        import Path.relativeTo
        val frontendStatics = (`guide-homepage` / Compile / compileAndOptimizeStatics).value
        (frontendStatics.allPaths --- frontendStatics).pair(relativeTo(frontendStatics.getParentFile))
      },

      // add guide statics to the package
      Universal / mappings ++= {
        import Path.relativeTo
        val frontendStatics = (`guide-guide` / Compile / compileAndOptimizeStatics).value
        (frontendStatics.allPaths --- frontendStatics).pair(relativeTo(frontendStatics.getParentFile))
      },

      dockerExposedPorts += 8080, // should match ui.server.port
      dockerEnvVars += "DISABLE_FILE_LOGGING" -> "true",
      dockerBaseImage := "eclipse-temurin:17-jdk-jammy",
      dockerUpdateLatest := true,
    )

lazy val `guide-selenium` =
  jvmProject(project.in(file("guide/selenium")))
    .dependsOn(`guide-backend`)
    .settings(
      noPublishSettings,
      crossScalaVersions := Seq(Dependencies.versionOfScala),

      libraryDependencies ++= Dependencies.seleniumDeps,

      Test / parallelExecution := false,

      Test / compile := (Test / compile)
        .dependsOn(
          `guide-homepage` / Compile / compileStatics,
          `guide-guide` / Compile / compileStatics,
        )
        .value,
    )

lazy val benchmarksJVM = project
  .in(file("benchmarks"))
  .enablePlugins(JmhPlugin)
  .dependsOn(jvmLibraries.map(p => p: ClasspathDep[ProjectReference]): _*)
  .settings(
    commonSettings,
    noPublishSettings,
  )
