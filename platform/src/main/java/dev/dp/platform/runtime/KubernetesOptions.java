package dev.dp.platform.runtime;

/** Operator-configurable Kubernetes defaults used by {@link KubernetesRuntime}. */
public record KubernetesOptions(
        String kubectl,
        String ingressClass,
        String ingressNamespace,
        String clusterIssuer,
        String imagePullSecret,
        String storageClass,
        String volumeSize,
        String namespaceCpuQuota,
        String namespaceMemoryQuota,
        String namespacePodQuota,
        boolean restrictEgress,
        String prometheusUrl,
        String runtimeNodeSelector,
        String runtimeTolerations
) {
    public KubernetesOptions {
        kubectl = blank(kubectl) ? "kubectl" : kubectl.trim();
        ingressClass = blank(ingressClass) ? "" : ingressClass.trim();
        ingressNamespace = blank(ingressNamespace) ? "ingress-nginx" : ingressNamespace.trim();
        clusterIssuer = blank(clusterIssuer) ? "" : clusterIssuer.trim();
        imagePullSecret = blank(imagePullSecret) ? "" : imagePullSecret.trim();
        storageClass = blank(storageClass) ? "" : storageClass.trim();
        volumeSize = blank(volumeSize) ? "1Gi" : volumeSize.trim();
        namespaceCpuQuota = blank(namespaceCpuQuota) ? "64" : namespaceCpuQuota.trim();
        namespaceMemoryQuota = blank(namespaceMemoryQuota) ? "256Gi" : namespaceMemoryQuota.trim();
        namespacePodQuota = blank(namespacePodQuota) ? "500" : namespacePodQuota.trim();
        prometheusUrl = blank(prometheusUrl) ? "" : prometheusUrl.trim().replaceAll("/+$", "");
        runtimeNodeSelector = blank(runtimeNodeSelector) ? "" : runtimeNodeSelector.trim();
        runtimeTolerations = blank(runtimeTolerations) ? "" : runtimeTolerations.trim();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
