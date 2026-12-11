import java.util.concurrent.ThreadLocalRandom

try {
    execWithSystemLogging("docker", "version", "--format", "'{{.Server.Version}}'")
} catch (Exception ignored) {
    return
}

// the image goal reuses the application that package built instead of building it again
String buildLog = new File(basedir, "build.log").text
assert buildLog.contains("Building the container image from the application built in")

String image = "${System.getProperty("user.name")}/container-build-jib-from-build-output:0.1-SNAPSHOT"
assert execWithSystemLogging("docker", "images", image)
Properties recorded = new Properties()
new File(basedir, "target/quarkus-container-image.properties").withInputStream { recorded.load(it) }
assert recorded.getProperty("metadata.container-image") == image

String containerName = "container-build-jib-from-build-output-" + ThreadLocalRandom.current().nextInt(10000)
int hostPort = 12346
assert execWithSystemLogging("docker", "run", "-d", "-p", "$hostPort:8080", "--name", containerName, image)
try {
    int i = 0
    while (true) {
        try {
            assert "http://localhost:$hostPort/hello".toURL().text == "hello"
            break
        } catch (IOException e) {
            Thread.sleep(2000)
            if ((i++) >= 10) {
                throw new RuntimeException("Unable to determine if container is running", e)
            }
        }
    }
} finally {
    execWithSystemLogging("docker", "rm", "-f", containerName)
    execWithSystemLogging("docker", "rmi", image)
}

boolean execWithSystemLogging(String... command) {
    def process = new ProcessBuilder(command).inheritIO().start()
    return process.waitFor() == 0
}
