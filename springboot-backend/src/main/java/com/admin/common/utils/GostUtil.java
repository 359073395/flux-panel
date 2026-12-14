package com.admin.common.utils;

import com.admin.common.dto.GostDto;
import com.admin.entity.Forward;
import com.admin.entity.Tunnel;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.Objects;

public class GostUtil {

    private static final long CHAIN_FAIL_TIMEOUT_NS = 600_000_000_000L;

    public static boolean isProxyMode(Forward forward) {
        return forward != null && forward.getForwardType() != null && forward.getForwardType() == 1;
    }

    public static String normalizeInProtocol(String inProtocol) {
        if ("socks5".equalsIgnoreCase(inProtocol) || "socks".equalsIgnoreCase(inProtocol)) {
            return "socks5";
        }
        if ("http".equalsIgnoreCase(inProtocol)) {
            return "http";
        }
        return "auto";
    }

    public static GostDto AddLimiters(Long node_id, Long name, String speed) {
        JSONObject data = createLimiterData(name, speed);
        return WebSocketServer.send_msg(node_id, data, "AddLimiters");
    }

    public static GostDto UpdateLimiters(Long node_id, Long name, String speed) {
        JSONObject data = createLimiterData(name, speed);
        JSONObject req = new JSONObject();
        req.put("limiter", name + "");
        req.put("data", data);
        return WebSocketServer.send_msg(node_id, req, "UpdateLimiters");
    }

    public static GostDto DeleteLimiters(Long node_id, Long name) {
        JSONObject req = new JSONObject();
        req.put("limiter", name + "");
        return WebSocketServer.send_msg(node_id, req, "DeleteLimiters");
    }

    public static GostDto AddService(Long node_id, String name, Integer in_port, Integer limiter, String remoteAddr, Integer fow_type, Tunnel tunnel, String strategy, String interfaceName) {
        return AddService(node_id, name, in_port, limiter, remoteAddr, fow_type, tunnel, strategy, interfaceName, null);
    }

    public static GostDto AddService(Long node_id, String name, Integer in_port, Integer limiter, String remoteAddr, Integer fow_type, Tunnel tunnel, String strategy, String interfaceName, Forward forward) {
        JSONArray services = buildMainServices(name, in_port, limiter, remoteAddr, fow_type, tunnel, strategy, interfaceName, forward);
        return WebSocketServer.send_msg(node_id, services, "AddService");
    }

    public static GostDto UpdateService(Long node_id, String name, Integer in_port, Integer limiter, String remoteAddr, Integer fow_type, Tunnel tunnel, String strategy, String interfaceName) {
        return UpdateService(node_id, name, in_port, limiter, remoteAddr, fow_type, tunnel, strategy, interfaceName, null);
    }

    public static GostDto UpdateService(Long node_id, String name, Integer in_port, Integer limiter, String remoteAddr, Integer fow_type, Tunnel tunnel, String strategy, String interfaceName, Forward forward) {
        JSONArray services = buildMainServices(name, in_port, limiter, remoteAddr, fow_type, tunnel, strategy, interfaceName, forward);
        return WebSocketServer.send_msg(node_id, services, "UpdateService");
    }

    private static JSONArray buildMainServices(String name, Integer in_port, Integer limiter, String remoteAddr, Integer fow_type, Tunnel tunnel, String strategy, String interfaceName, Forward forward) {
        JSONArray services = new JSONArray();
        if (isProxyMode(forward)) {
            services.add(createProxyServiceConfig(name, in_port, limiter, tunnel, interfaceName, forward));
        } else {
            String[] protocols = {"tcp", "udp"};
            for (String protocol : protocols) {
                services.add(createServiceConfig(name, in_port, limiter, remoteAddr, protocol, fow_type, tunnel, strategy, interfaceName));
            }
        }
        return services;
    }

    public static GostDto DeleteService(Long node_id, String name) {
        return DeleteService(node_id, name, false);
    }

    public static GostDto DeleteService(Long node_id, String name, boolean proxyMode) {
        JSONObject data = new JSONObject();
        JSONArray services = new JSONArray();
        services.add(name + "_tcp");
        if (!proxyMode) {
            services.add(name + "_udp");
        }
        data.put("services", services);
        return WebSocketServer.send_msg(node_id, data, "DeleteService");
    }

    public static GostDto AddRemoteService(Long node_id, String name, Integer out_port, String remoteAddr, String protocol, String strategy, String interfaceName) {
        return AddRemoteService(node_id, name, out_port, remoteAddr, protocol, strategy, interfaceName, false);
    }

    public static GostDto AddRemoteService(Long node_id, String name, Integer out_port, String remoteAddr, String protocol, String strategy, String interfaceName, boolean proxyMode) {
        JSONObject data = buildRemoteServiceConfig(name, out_port, remoteAddr, protocol, strategy, interfaceName, proxyMode);
        JSONArray services = new JSONArray();
        services.add(data);
        return WebSocketServer.send_msg(node_id, services, "AddService");
    }

    public static GostDto UpdateRemoteService(Long node_id, String name, Integer out_port, String remoteAddr, String protocol, String strategy, String interfaceName) {
        return UpdateRemoteService(node_id, name, out_port, remoteAddr, protocol, strategy, interfaceName, false);
    }

    public static GostDto UpdateRemoteService(Long node_id, String name, Integer out_port, String remoteAddr, String protocol, String strategy, String interfaceName, boolean proxyMode) {
        JSONObject data = buildRemoteServiceConfig(name, out_port, remoteAddr, protocol, strategy, interfaceName, proxyMode);
        JSONArray services = new JSONArray();
        services.add(data);
        return WebSocketServer.send_msg(node_id, services, "UpdateService");
    }

    private static JSONObject buildRemoteServiceConfig(String name, Integer out_port, String remoteAddr, String protocol, String strategy, String interfaceName, boolean proxyMode) {
        JSONObject data = new JSONObject();
        data.put("name", name + "_tls");
        data.put("addr", ":" + out_port);

        if (StringUtils.isNotBlank(interfaceName)) {
            JSONObject metadata = new JSONObject();
            metadata.put("interface", interfaceName);
            data.put("metadata", metadata);
        }

        JSONObject handler = new JSONObject();
        handler.put("type", "relay");
        if (proxyMode) {
            handler.put("chain", name + "_chains");
        }
        data.put("handler", handler);

        JSONObject listener = new JSONObject();
        listener.put("type", protocol);
        data.put("listener", listener);

        if (!proxyMode) {
            data.put("forwarder", createForwarder(remoteAddr, strategy));
        }
        return data;
    }

    public static GostDto DeleteRemoteService(Long node_id, String name) {
        JSONArray data = new JSONArray();
        data.add(name + "_tls");
        JSONObject req = new JSONObject();
        req.put("services", data);
        return WebSocketServer.send_msg(node_id, req, "DeleteService");
    }

    public static GostDto PauseService(Long node_id, String name) {
        return PauseService(node_id, name, false);
    }

    public static GostDto PauseService(Long node_id, String name, boolean proxyMode) {
        JSONObject data = new JSONObject();
        JSONArray services = new JSONArray();
        services.add(name + "_tcp");
        if (!proxyMode) {
            services.add(name + "_udp");
        }
        data.put("services", services);
        return WebSocketServer.send_msg(node_id, data, "PauseService");
    }

    public static GostDto ResumeService(Long node_id, String name) {
        return ResumeService(node_id, name, false);
    }

    public static GostDto ResumeService(Long node_id, String name, boolean proxyMode) {
        JSONObject data = new JSONObject();
        JSONArray services = new JSONArray();
        services.add(name + "_tcp");
        if (!proxyMode) {
            services.add(name + "_udp");
        }
        data.put("services", services);
        return WebSocketServer.send_msg(node_id, data, "ResumeService");
    }

    public static GostDto PauseRemoteService(Long node_id, String name) {
        JSONObject data = new JSONObject();
        JSONArray services = new JSONArray();
        services.add(name + "_tls");
        data.put("services", services);
        return WebSocketServer.send_msg(node_id, data, "PauseService");
    }

    public static GostDto ResumeRemoteService(Long node_id, String name) {
        JSONObject data = new JSONObject();
        JSONArray services = new JSONArray();
        services.add(name + "_tls");
        data.put("services", services);
        return WebSocketServer.send_msg(node_id, data, "ResumeService");
    }

    public static GostDto AddChains(Long node_id, String name, String remoteAddr, String protocol, String interfaceName) {
        JSONObject data = buildRelayChainConfig(name, remoteAddr, protocol, interfaceName);
        return WebSocketServer.send_msg(node_id, data, "AddChains");
    }

    public static GostDto UpdateChains(Long node_id, String name, String remoteAddr, String protocol, String interfaceName) {
        JSONObject data = buildRelayChainConfig(name, remoteAddr, protocol, interfaceName);
        JSONObject req = new JSONObject();
        req.put("chain", name + "_chains");
        req.put("data", data);
        return WebSocketServer.send_msg(node_id, req, "UpdateChains");
    }

    public static GostDto AddProxyChains(Long node_id, String name, String remoteAddr, String strategy, String interfaceName) {
        JSONObject data = buildProxyChainConfig(name, remoteAddr, strategy, interfaceName);
        return WebSocketServer.send_msg(node_id, data, "AddChains");
    }

    public static GostDto UpdateProxyChains(Long node_id, String name, String remoteAddr, String strategy, String interfaceName) {
        JSONObject data = buildProxyChainConfig(name, remoteAddr, strategy, interfaceName);
        JSONObject req = new JSONObject();
        req.put("chain", name + "_chains");
        req.put("data", data);
        return WebSocketServer.send_msg(node_id, req, "UpdateChains");
    }

    public static GostDto DeleteChains(Long node_id, String name) {
        JSONObject data = new JSONObject();
        data.put("chain", name + "_chains");
        return WebSocketServer.send_msg(node_id, data, "DeleteChains");
    }

    private static JSONObject buildRelayChainConfig(String name, String remoteAddr, String protocol, String interfaceName) {
        JSONObject dialer = new JSONObject();
        dialer.put("type", protocol);
        if (Objects.equals(protocol, "quic")) {
            JSONObject metadata = new JSONObject();
            metadata.put("keepAlive", true);
            metadata.put("ttl", "10s");
            dialer.put("metadata", metadata);
        }

        JSONObject connector = new JSONObject();
        connector.put("type", "relay");

        JSONObject node = new JSONObject();
        node.put("name", "node-" + name);
        node.put("addr", remoteAddr);
        node.put("connector", connector);
        node.put("dialer", dialer);

        if (StringUtils.isNotBlank(interfaceName)) {
            node.put("interface", interfaceName);
        }

        JSONArray nodes = new JSONArray();
        nodes.add(node);

        JSONObject hop = new JSONObject();
        hop.put("name", "hop-" + name);
        hop.put("nodes", nodes);

        JSONArray hops = new JSONArray();
        hops.add(hop);

        JSONObject data = new JSONObject();
        data.put("name", name + "_chains");
        data.put("hops", hops);
        return data;
    }

    private static JSONObject buildProxyChainConfig(String name, String remoteAddr, String strategy, String interfaceName) {
        List<ProxyTargetUtil.ProxyTarget> targets = ProxyTargetUtil.parseProxyList(remoteAddr);
        JSONArray nodes = new JSONArray();
        int num = 1;
        for (ProxyTargetUtil.ProxyTarget target : targets) {
            JSONObject dialer = new JSONObject();
            dialer.put("type", "tcp");

            JSONObject connector = new JSONObject();
            connector.put("type", target.getProtocol());
            if (StringUtils.isNotBlank(target.getUsername())) {
                JSONObject auth = new JSONObject();
                auth.put("username", target.getUsername());
                auth.put("password", target.getPassword() != null ? target.getPassword() : "");
                connector.put("auth", auth);
            }
            if ("socks5".equals(target.getProtocol())) {
                JSONObject md = new JSONObject();
                md.put("notls", true);
                connector.put("metadata", md);
            }

            JSONObject node = new JSONObject();
            node.put("name", "node_" + num);
            node.put("addr", target.getHostPort());
            node.put("connector", connector);
            node.put("dialer", dialer);
            if (StringUtils.isNotBlank(interfaceName)) {
                node.put("interface", interfaceName);
            }
            nodes.add(node);
            num++;
        }

        String validStrategy = StringUtils.isBlank(strategy) ? "fifo" : strategy;
        JSONObject selector = new JSONObject();
        selector.put("strategy", validStrategy);
        selector.put("maxFails", 1);
        // Chain parsing does not preprocess string durations, so pass nanoseconds directly.
        selector.put("failTimeout", CHAIN_FAIL_TIMEOUT_NS);

        JSONObject hop = new JSONObject();
        hop.put("name", "hop-" + name);
        hop.put("nodes", nodes);
        hop.put("selector", selector);

        JSONArray hops = new JSONArray();
        hops.add(hop);

        JSONObject data = new JSONObject();
        data.put("name", name + "_chains");
        data.put("hops", hops);
        return data;
    }

    private static JSONObject createLimiterData(Long name, String speed) {
        JSONObject data = new JSONObject();
        data.put("name", name.toString());
        JSONArray limits = new JSONArray();
        limits.add("$ " + speed + "MB " + speed + "MB");
        data.put("limits", limits);
        return data;
    }

    private static JSONObject createProxyServiceConfig(String name, Integer in_port, Integer limiter, Tunnel tunnel, String interfaceName, Forward forward) {
        JSONObject service = new JSONObject();
        service.put("name", name + "_tcp");
        service.put("addr", tunnel.getTcpListenAddr() + ":" + in_port);

        if (StringUtils.isNotBlank(interfaceName)) {
            JSONObject metadata = new JSONObject();
            metadata.put("interface", interfaceName);
            service.put("metadata", metadata);
        }

        if (limiter != null) {
            service.put("limiter", limiter.toString());
        }

        String inProtocol = normalizeInProtocol(forward.getInProtocol());
        JSONObject handler = new JSONObject();
        handler.put("type", inProtocol);
        handler.put("chain", name + "_chains");
        if (StringUtils.isNotBlank(forward.getInUser())) {
            JSONObject auth = new JSONObject();
            auth.put("username", forward.getInUser());
            auth.put("password", forward.getInPass() != null ? forward.getInPass() : "");
            handler.put("auth", auth);
        }
        if ("socks5".equals(inProtocol) || "auto".equals(inProtocol)) {
            JSONObject handlerMd = new JSONObject();
            handlerMd.put("notls", true);
            handler.put("metadata", handlerMd);
        }
        service.put("handler", handler);

        service.put("listener", createListener("tcp"));
        return service;
    }

    private static JSONObject createServiceConfig(String name, Integer in_port, Integer limiter, String remoteAddr, String protocol, Integer fow_type, Tunnel tunnel, String strategy, String interfaceName) {
        JSONObject service = new JSONObject();
        service.put("name", name + "_" + protocol);
        if (Objects.equals(protocol, "tcp")) {
            service.put("addr", tunnel.getTcpListenAddr() + ":" + in_port);
        } else {
            service.put("addr", tunnel.getUdpListenAddr() + ":" + in_port);
        }

        if (StringUtils.isNotBlank(interfaceName)) {
            JSONObject metadata = new JSONObject();
            metadata.put("interface", interfaceName);
            service.put("metadata", metadata);
        }

        // 添加限流器配置
        if (limiter != null) {
            service.put("limiter", limiter.toString());
        }

        // 配置处理器
        JSONObject handler = createHandler(protocol, name, fow_type);
        service.put("handler", handler);

        // 配置监听器
        JSONObject listener = createListener(protocol);
        service.put("listener", listener);

        // 端口转发需要配置转发器
        if (isPortForwarding(fow_type)) {
            JSONObject forwarder = createForwarder(remoteAddr, strategy);
            service.put("forwarder", forwarder);
        }
        return service;
    }

    private static JSONObject createHandler(String protocol, String name, Integer fow_type) {
        JSONObject handler = new JSONObject();
        handler.put("type", protocol);

        // 隧道转发需要添加链配置
        if (isTunnelForwarding(fow_type)) {
            handler.put("chain", name + "_chains");
        }

        return handler;
    }

    private static JSONObject createListener(String protocol) {
        JSONObject listener = new JSONObject();
        listener.put("type", protocol);
        if (Objects.equals(protocol, "udp")) {
            JSONObject metadata = new JSONObject();
            metadata.put("keepAlive", true);
            listener.put("metadata", metadata);
        }
        return listener;
    }

    private static JSONObject createForwarder(String remoteAddr, String strategy) {
        JSONObject forwarder = new JSONObject();
        JSONArray nodes = new JSONArray();

        String[] split = remoteAddr.split(",");
        int num = 1;
        for (String addr : split) {
            JSONObject node = new JSONObject();
            node.put("name", "node_" + num);
            node.put("addr", addr);
            nodes.add(node);
            num++;
        }

        if (strategy == null || strategy.equals("")) {
            strategy = "fifo";
        }

        forwarder.put("nodes", nodes);

        JSONObject selector = new JSONObject();
        selector.put("strategy", strategy);
        selector.put("maxFails", 1);
        selector.put("failTimeout", "600s");
        forwarder.put("selector", selector);
        return forwarder;
    }

    private static boolean isPortForwarding(Integer fow_type) {
        return fow_type != null && fow_type == 1;
    }

    private static boolean isTunnelForwarding(Integer fow_type) {
        return fow_type != null && fow_type != 1;
    }
}
