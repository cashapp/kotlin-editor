package cash.grammar.kotlindsl.utils

import cash.grammar.kotlindsl.model.DependencyDeclaration
import cash.grammar.kotlindsl.model.DependencyDeclaration.Capability
import cash.grammar.kotlindsl.model.DependencyDeclaration.Identifier
import cash.grammar.kotlindsl.model.DependencyDeclaration.Identifier.Companion.asSimpleIdentifier
import cash.grammar.kotlindsl.model.DependencyDeclaration.Type
import cash.grammar.kotlindsl.parse.Parser
import cash.grammar.kotlindsl.utils.test.TestErrorListener
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

internal class DependencyExtractorTest {

  @ParameterizedTest(name = "{0}")
  @MethodSource("declarations")
  fun `can parse dependency declarations`(testCase: TestCase) {
    // Given
    val buildScript = """
      dependencies {
        ${testCase.fullText}
      }
    """.trimIndent()

    // When
    val scriptListener = listenerFor(buildScript)

    // Then
    assertThat(scriptListener.dependencyDeclarations).containsExactly(testCase.toDependencyDeclaration())
    assertThat(scriptListener.dependencyDeclarationsStatements).containsExactly(testCase.fullText)
  }

  @Test
  fun `a complex script can be fully parsed`() {
    // Given
    val buildScript = """
      dependencies {
        api(libs.magic)
        
        add("extraImplementation", libs.fortyTwo)
        
        val complex = "a:complex:${'$'}expression"
                
        if (org.apache.tools.ant.taskdefs.condition.Os.isArch("aarch64")) {
          // Multi-line comment about why we're
          // doing this.
          testImplementation("io.github.ganadist.sqlite4java:libsqlite4java-osx-aarch64:1.0.392")
        }
      }
    """.trimIndent()

    // When
    val scriptListener = listenerFor(buildScript)

    // Then
    assertThat(scriptListener.dependencyDeclarations).containsExactly(
      DependencyDeclaration(
        configuration = "api",
        identifier = "libs.magic".asSimpleIdentifier()!!,
        capability = DependencyDeclaration.Capability.DEFAULT,
        type = DependencyDeclaration.Type.MODULE,
        fullText = "api(libs.magic)",
      )
    )
    assertThat(scriptListener.dependencyDeclarationsStatements).containsExactly("api(libs.magic)")
    assertThat(scriptListener.statements).containsExactly(
      "add(\"extraImplementation\", libs.fortyTwo)",
      "val complex = \"a:complex:${'$'}expression\"",
      // The whitespace below is a bit wonky, but it's an artifact of the test fixture, not the API.
      """
        if (org.apache.tools.ant.taskdefs.condition.Os.isArch("aarch64")) {
            // Multi-line comment about why we're
            // doing this.
            testImplementation("io.github.ganadist.sqlite4java:libsqlite4java-osx-aarch64:1.0.392")
          }
      """.trimIndent()
    )
  }

  @Test
  fun `can parse complex declarations`() {
    // Given
    val buildScript = """
      dependencies {
        implementation(group = "com.foo", name = "bar", version = libs.versions.bar.get(), configuration = "ohno", classifier = "classified", ext = "why") {
          isTransitive = false
        }
        
        api(group = "com.foo", name = "bar", version = "1.0")
      }
    """.trimIndent()

    // When
    val scriptListener = listenerFor(buildScript)

    // Then
    assertThat(scriptListener.dependencyDeclarations).containsExactly(
      DependencyDeclaration(
        configuration = "implementation",
        identifier = "\"com.foo:bar:\${libs.versions.bar.get()}\"".asSimpleIdentifier()!!,
        capability = DependencyDeclaration.Capability.DEFAULT,
        type = DependencyDeclaration.Type.MODULE,
        producerConfiguration = "ohno",
        classifier = "classified",
        ext = "why",
        // The whitespace below is a bit wonky, but it's an artifact of the test fixture, not the API.
        fullText = """
            implementation(group = "com.foo", name = "bar", version = libs.versions.bar.get(), configuration = "ohno", classifier = "classified", ext = "why") {
                isTransitive = false
              }
          """.trimIndent(),
        precedingComment = null,
        isComplex = true,
      ),
      DependencyDeclaration(
        configuration = "api",
        identifier = "\"com.foo:bar:1.0\"".asSimpleIdentifier()!!,
        capability = Capability.DEFAULT,
        type = Type.MODULE,
        fullText = """api(group = "com.foo", name = "bar", version = "1.0")""",
        isComplex = true,
      )
    )
  }

  @Test
  fun `can parse a project() dependency`() {
    // Given
    val buildScript = """
      testing.suites {
        register("compatibilityTest", JvmTestSuite::class) {
          useJUnitJupiter(libs.versions.junit.jupiter)
      
          dependencies {
            implementation(project())
          }
        }
      }
    """.trimIndent()

    // When
    val scriptListener = listenerFor(buildScript)

    // Then
    assertThat(scriptListener.dependencyDeclarations).containsExactly(
      DependencyDeclaration(
        configuration = "implementation",
        identifier = "project()".asSimpleIdentifier()!!,
        capability = Capability.DEFAULT,
        type = Type.PROJECT,
        fullText = "implementation(project())",
      )
    )
  }

  // project.sourcesets["test"].output is a `FileCollection`. It's also a `PostfixUnaryExpression` that has three
  // `PostfixUnarySuffix`es after its `PrimaryExpression`.
  // https://github.com/square/gradle-dependencies-sorter/issues/148
  @Test
  fun `can parse a a sourceSet output`() {
    // Given
    val buildScript = """
        testing {
          suites {
            val testReceiveSpansDisabled by registering(JvmTestSuite::class) {
              dependencies {
                implementation(project(":instrumentation:spring:spring-jms:spring-jms-2.0:testing"))
                // has three PostfixUnarySuffixes
                implementation(project.sourceSets["test"].output)
              }
            }
          }
        }
    """.trimIndent()

    // When
    val scriptListener = listenerFor(buildScript)

    // Then
    assertThat(scriptListener.dependencyDeclarations).containsExactly(
      DependencyDeclaration(
        configuration = "implementation",
        identifier = "\":instrumentation:spring:spring-jms:spring-jms-2.0:testing\"".asSimpleIdentifier()!!,
        capability = Capability.DEFAULT,
        type = Type.PROJECT,
        fullText = "implementation(project(\":instrumentation:spring:spring-jms:spring-jms-2.0:testing\"))",
      ),
      DependencyDeclaration(
        configuration = "implementation",
        identifier = "project.sourceSets[\"test\"].output".asSimpleIdentifier()!!,
        capability = Capability.DEFAULT,
        type = Type.PROJECT,
        fullText = "implementation(project.sourceSets[\"test\"].output)",
        precedingComment = "// has three PostfixUnarySuffixes",
      ),
    )
  }

  @Test
  fun `can parse dependency declarations using dot syntax`() {
    // Given
    val buildScript = """
        dependencies {
          api(projects.redwoodLayoutWidget)
        }
    """.trimIndent()

    // When
    val scriptListener = listenerFor(buildScript)

    // Then
    assertThat(scriptListener.dependencyDeclarations).containsExactly(
      DependencyDeclaration(
        configuration = "api",
        identifier = "projects.redwoodLayoutWidget".asSimpleIdentifier()!!,
        capability = Capability.DEFAULT,
        type = Type.PROJECT,
        fullText = "api(projects.redwoodLayoutWidget)",
      ),
    )
  }

  // https://github.com/square/gradle-dependencies-sorter/issues/153
  @Test
  fun `can parse multiplatform dependency declarations using dot syntax`() {
    // Given
    val buildScript = """
        kotlin {
          sourceSets.commonMain.dependencies {
            api(projects.redwoodLayoutWidget)
          }
        }
    """.trimIndent()

    // When
    val scriptListener = listenerFor(buildScript)

    // Then
    assertThat(scriptListener.dependencyDeclarations).containsExactly(
      DependencyDeclaration(
        configuration = "api",
        identifier = "projects.redwoodLayoutWidget".asSimpleIdentifier()!!,
        capability = Capability.DEFAULT,
        type = Type.PROJECT,
        fullText = "api(projects.redwoodLayoutWidget)",
      ),
    )
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(
    strings = [
      "npm(\"foo\", libs.versions.foo.get())",
      "npm(name = \"foo\", version = \"1.0\")",
      "npm(version = \"1.0\", name = \"foo\")",
      "npm(\"foo\", \"1.0\", generateExternals = true)",
      "devNpm(\"foo\", libs.versions.foo.get())",
      "optionalNpm(\"foo\", libs.versions.foo.get())",
      "peerNpm(\"foo\", libs.versions.foo.get())",
      "kotlin(\"foo\", libs.versions.foo.get())",
      "custom(\"foo\", bar)",
    ]
  )
  fun `uses the full expression as the identifier for unrecognized functions`(expression: String) {
    // Given
    val buildScript = """
        kotlin {
          sourceSets {
            jsMain.dependencies {
              api("g:a:v")
              // comment
              implementation($expression)
              implementation(project(":foo"))
            }
          }
        }
    """.trimIndent()

    // When
    val scriptListener = listenerFor(buildScript)

    // Then
    assertThat(scriptListener.dependencyDeclarations).containsExactly(
      DependencyDeclaration(
        configuration = "api",
        identifier = "\"g:a:v\"".asSimpleIdentifier()!!,
        capability = Capability.DEFAULT,
        type = Type.MODULE,
        fullText = "api(\"g:a:v\")",
      ),
      DependencyDeclaration(
        configuration = "implementation",
        identifier = expression.replace(" ", "").asSimpleIdentifier()!!,
        capability = Capability.DEFAULT,
        type = Type.MODULE,
        fullText = "implementation($expression)",
        precedingComment = "// comment",
      ),
      DependencyDeclaration(
        configuration = "implementation",
        identifier = "\":foo\"".asSimpleIdentifier()!!,
        capability = Capability.DEFAULT,
        type = Type.PROJECT,
        fullText = "implementation(project(\":foo\"))",
      ),
    )
  }

  @Test
  fun `treats npm declarations without a configuration as statements`() {
    // Given
    val buildScript = """
        kotlin {
          sourceSets {
            jsMain.dependencies {
              api("g:a:v")
              npm("foo", "1.0")
              devNpm("bar", libs.versions.bar.get())
            }
          }
        }
    """.trimIndent()

    // When
    val scriptListener = listenerFor(buildScript)

    // Then
    assertThat(scriptListener.dependencyDeclarationsStatements).containsExactly("api(\"g:a:v\")")
    assertThat(scriptListener.statements).containsExactly(
      "npm(\"foo\", \"1.0\")",
      "devNpm(\"bar\", libs.versions.bar.get())",
    )
  }

  private fun listenerFor(buildScript: String): TestListener {
    return Parser(
      file = buildScript,
      errorListener = TestErrorListener {
        throw RuntimeException("Syntax error: ${it?.message}", it)
      },
      listenerFactory = { input, tokens, _ -> TestListener(input, tokens) }
    ).listener()
  }

  private companion object {
    @JvmStatic
    fun declarations(): List<TestCase> = listOf(
      TestCase(
        displayName = "raw string coordinates",
        fullText = "api(\"g:a:v\")",
        configuration = "api",
        identifier = "\"g:a:v\"",
        capability = Capability.DEFAULT,
        type = Type.MODULE,
      ),
      /*
       * This case might look like this in a build script:
       * ```
       * val gav = "g:a:v"
       * dependencies {
       *   api(gav)
       * }
       * ```
       */
      TestCase(
        displayName = "extracted string coordinates",
        fullText = "api(gav)",
        configuration = "api",
        identifier = "gav",
        capability = Capability.DEFAULT,
        type = Type.MODULE,
      ),
      /*
       * This case might look like this in a build script:
       * ```
       * val gav = "g:a:v"
       * dependencies {
       *   api(platform(gav))
       * }
       * ```
       */
      TestCase(
        displayName = "extracted string coordinates for a platform",
        fullText = "api(platform(gav))",
        configuration = "api",
        identifier = "gav",
        capability = Capability.PLATFORM,
        type = Type.MODULE,
      ),
      /*
       * This case might look like this in a build script:
       * ```
       * val proj = ":project"
       * dependencies {
       *   api(platform(project(proj)))
       * }
       * ```
       */
      TestCase(
        displayName = "extracted string coordinates for a platform on a project",
        fullText = "api(platform(project(proj)))",
        configuration = "api",
        identifier = "proj",
        capability = Capability.PLATFORM,
        type = Type.PROJECT,
      ),
      TestCase(
        displayName = "version catalog accessor",
        fullText = "implementation(libs.gAV)",
        configuration = "implementation",
        identifier = "libs.gAV",
        capability = Capability.DEFAULT,
        type = Type.MODULE,
      ),
      TestCase(
        displayName = "project dependency",
        fullText = "textFixturesApi(project(\":has-test-fixtures\"))",
        configuration = "textFixturesApi",
        identifier = "\":has-test-fixtures\"",
        capability = Capability.DEFAULT,
        type = Type.PROJECT,
      ),
      TestCase(
        displayName = "project dependency on configuration",
        fullText = """api(project(":foo", "shadow"))""",
        configuration = "api",
        identifier = Identifier(path = "\":foo\"", configuration = "\"shadow\""),
        capability = Capability.DEFAULT,
        type = Type.PROJECT,
        producerConfiguration = "\"shadow\"",
      ),
      TestCase(
        displayName = "testFixtures capability for project dependency",
        fullText = "testImplementation(testFixtures(project(\":has-test-fixtures\")))",
        configuration = "testImplementation",
        identifier = "\":has-test-fixtures\"",
        capability = Capability.TEST_FIXTURES,
        type = Type.PROJECT,
      ),
      TestCase(
        displayName = "platform capability for version catalog dependency",
        fullText = "implementation(platform(libs.bigBom))",
        configuration = "implementation",
        identifier = "libs.bigBom",
        capability = Capability.PLATFORM,
        type = Type.MODULE,
      ),
      TestCase(
        displayName = "enforcedPlatform capability for version catalog dependency",
        fullText = "implementation(enforcedPlatform(libs.bigBom))",
        configuration = "implementation",
        identifier = "libs.bigBom",
        capability = Capability.ENFORCED_PLATFORM,
        type = Type.MODULE,
      ),
      TestCase(
        displayName = "gradleApi",
        fullText = "api(gradleApi())",
        configuration = "api",
        identifier = "gradleApi()",
        capability = Capability.DEFAULT,
        type = Type.GRADLE_DISTRIBUTION,
      ),
      TestCase(
        displayName = "version-catalog-workaround",
        fullText = "implementation(files(libs::class.java.superclass.protectionDomain.codeSource.location))",
        configuration = "implementation",
        identifier = "libs::class.java.superclass.protectionDomain.codeSource.location",
        capability = Capability.DEFAULT,
        type = Type.FILES,
      ),
    )
  }

  internal class TestCase(
    val displayName: String,
    val fullText: String,
    val configuration: String,
    val identifier: Identifier,
    val capability: Capability,
    val type: Type,
    val producerConfiguration: String? = null,
    val precedingComment: String? = null
  ) {

    constructor(
      displayName: String,
      fullText: String,
      configuration: String,
      identifier: String,
      capability: Capability,
      type: Type,
      producerConfiguration: String? = null,
      precedingComment: String? = null
    ) : this(
      displayName = displayName,
      fullText = fullText,
      configuration = configuration,
      identifier = identifier.asSimpleIdentifier()!!,
      capability = capability,
      type = type,
      producerConfiguration = producerConfiguration,
      precedingComment = precedingComment,
    )

    override fun toString(): String = displayName

    fun toDependencyDeclaration(): DependencyDeclaration {
      return DependencyDeclaration(
        configuration = configuration,
        identifier = identifier,
        capability = capability,
        type = type,
        fullText = fullText,
        producerConfiguration = producerConfiguration,
        precedingComment = precedingComment,
      )
    }
  }
}
