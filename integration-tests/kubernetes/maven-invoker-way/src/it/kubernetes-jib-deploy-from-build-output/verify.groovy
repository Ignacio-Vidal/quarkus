import io.dekorate.utils.Serialization
import io.fabric8.kubernetes.api.model.KubernetesList

String buildLog = new File(basedir, "build.log").text
// the deployment uses what quarkus:build wrote, rather than building the application again
assert buildLog.contains("Deploying the application built in")

File kubernetesYml = new File(basedir, "target/kubernetes/kubernetes.yml")
kubernetesYml.withInputStream { stream ->
    KubernetesList list = Serialization.unmarshalAsList(stream)
    assert list.items.find { r -> r.kind == "Deployment" }.metadata.name == "kubernetes-jib-deploy-from-build-output"
}

File image = new File(basedir, "target/quarkus-container-image.properties")
if (buildLog.contains("BUILD SUCCESS")) {
    assert buildLog.contains("Applied: Deployment kubernetes-jib-deploy-from-build-output")
    assert image.exists()
}
