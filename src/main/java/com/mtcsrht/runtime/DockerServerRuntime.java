package com.mtcsrht.runtime;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.exception.NotModifiedException;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.transport.DockerHttpClient;
import com.github.dockerjava.zerodep.ZerodepDockerHttpClient;
import com.mtcsrht.routing.Backend;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

public class DockerServerRuntime implements AutoCloseable, ServerRuntime {

    private static final String HEALTHY = "healthy";
    private static final int STOP_TIMEOUT_SECONDS = 60;

    private static final Logger log = LoggerFactory.getLogger(DockerServerRuntime.class);
    private final DockerClient client;

    public DockerServerRuntime() {
        DockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder().build();
        DockerHttpClient http = new ZerodepDockerHttpClient.Builder()
                .dockerHost(config.getDockerHost())
                .sslConfig(config.getSSLConfig())
                .build();
        client = DockerClientImpl.getInstance(config, http);
        client.pingCmd().exec();
    }

    @Override
    public void close() throws IOException {
        client.close();
    }

    @Override
    public void start(Backend backend) {
        try {
            client.startContainerCmd(backend.serverId()).exec();
        } catch (NotModifiedException e) {
            log.debug("{} already running", backend.serverId());
        }
    }

    @Override
    public void stop(Backend backend) {
        try {
            client.stopContainerCmd(backend.serverId()).withTimeout(STOP_TIMEOUT_SECONDS).exec();
        } catch (NotModifiedException e) {
            log.debug("{} already stopped", backend.serverId());
        }
    }

    @Override
    public boolean isReady(Backend backend) {
        var health = client.inspectContainerCmd(backend.serverId()).exec().getState().getHealth();
        return health != null && health.getStatus().equals(HEALTHY);
    }
}
