/*******************************************************************************
 * Copyright (C) 2005, 2025 Wolfgang Schramm and Contributors
 *
 * This program is free software; you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation version 2 of the License.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110, USA
 *******************************************************************************/
package net.tourbook.importdata;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;
import io.modelcontextprotocol.spec.McpSchema.Tool;

import java.util.concurrent.CopyOnWriteArrayList;

import net.tourbook.common.util.StatusUtil;

import org.eclipse.jetty.ee11.servlet.ServletContextHandler;
import org.eclipse.jetty.ee11.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;

/**
 * Creates and manages the lifecycle of the MyTourbook MCP (Model Context Protocol) server.
 * <p>
 * The server is built with the MCP Java SDK, see
 * <a href="https://java.sdk.modelcontextprotocol.io/latest/server/">MCP Java SDK - Server</a>,
 * and uses the <b>Streamable HTTP</b> transport which is hosted in an embedded Jetty server.
 * <p>
 * MCP clients connect to {@link #getServerUrl()}, e.g. <code>http://localhost:8765/mcp</code>.
 * The server is bound to the loopback interface only and the Origin/Host headers are validated
 * to prevent DNS rebinding attacks from web pages.
 * <p>
 * Required jars in <code>net.tourbook.ext.jars</code>: mcp-core, mcp-json-jackson2, reactor-core,
 * reactive-streams, slf4j-api, jackson-databind, jakarta.servlet-api, jetty-* (ee11).
 */
public class MCPServerManager {

	private static final String					SERVER_NAME				= "MyTourBook";	//$NON-NLS-1$
	private static final String					SERVER_VERSION			= "1.0.0";		//$NON-NLS-1$

	private static final String					SERVER_HOST				= "127.0.0.1";	//$NON-NLS-1$
	private static final int					SERVER_PORT				= 8765;
	private static final String					MCP_ENDPOINT			= "/mcp";		//$NON-NLS-1$

	/**
	 * A JSON schema validator is required by the server builder, the SDK default
	 * (mcp-json-jackson2) pulls in the networknt json-schema-validator with several more jars, so
	 * schema validation is disabled with this validator and with
	 * <code>validateToolInputs(false)</code>.
	 */
	private static final JsonSchemaValidator	NO_OP_SCHEMA_VALIDATOR	= (schema, structuredContent) -> JsonSchemaValidator.ValidationResponse
			.asValid(null);

	private static MCPServerManager				_instance;

	private final Object						_lockObject				= new Object();

	/**
	 * Listeners which are notified when the server is started or stopped, they can be called from
	 * any thread
	 */
	private final CopyOnWriteArrayList<Runnable>	_stateListeners			= new CopyOnWriteArrayList<>();

	private McpJsonMapper						_jsonMapper;
	private McpSyncServer						_mcpServer;
	private Server								_httpServer;

	private MCPServerManager() {}

	/**
	 * Get the singleton instance of MCPServerManager
	 *
	 * @return the MCPServerManager instance
	 */
	public static synchronized MCPServerManager getInstance() {

		if (_instance == null) {
			_instance = new MCPServerManager();
		}

		return _instance;
	}

	/**
	 * @return The URL to which MCP clients connect, e.g. <code>http://localhost:8765/mcp</code>
	 */
	public static String getServerUrl() {

		return "http://localhost:" + SERVER_PORT + MCP_ENDPOINT; //$NON-NLS-1$
	}

	/**
	 * Prepare the MCP server, the server itself is created in {@link #startServer()}.
	 *
	 * @return true if initialization was successful, false otherwise
	 */
	public boolean initializeServer() {

		synchronized (_lockObject) {

			try {

				if (_jsonMapper == null) {
					_jsonMapper = new JacksonMcpJsonMapper(new ObjectMapper());
				}

				return true;

			} catch (final Throwable e) {

				// a Throwable is caught because a missing jar causes a NoClassDefFoundError
				StatusUtil.log("[MCP Server] Error initializing MCP server", e); //$NON-NLS-1$

				return false;
			}
		}
	}

	/**
	 * Build the MCP server with all tools from {@link MCPServerIntegration} and start the HTTP
	 * server
	 *
	 * @return true if server started successfully, false otherwise
	 */
	public boolean startServer() {

		synchronized (_lockObject) {

			if (_mcpServer != null) {
				return true;
			}

			if (_jsonMapper == null && initializeServer() == false) {
				return false;
			}

			try {

				/*
				 * Allow only local clients, a web page in a browser must not be able to call the
				 * server (DNS rebinding), see "Security" in the SDK docs
				 */
				final DefaultServerTransportSecurityValidator securityValidator = DefaultServerTransportSecurityValidator.builder()
						.allowedOrigin("http://localhost:*") //$NON-NLS-1$
						.allowedOrigin("http://127.0.0.1:*") //$NON-NLS-1$
						.allowedHost("localhost:*") //$NON-NLS-1$
						.allowedHost("127.0.0.1:*") //$NON-NLS-1$
						.build();

				final HttpServletStreamableServerTransportProvider transportProvider = HttpServletStreamableServerTransportProvider.builder()
						.jsonMapper(_jsonMapper)
						.mcpEndpoint(MCP_ENDPOINT)
						.httpHeaderValidator(securityValidator)
						.build();

				/*
				 * MCP logging is deprecated since protocol version 2026-07-28 (SEP-2577), so it is
				 * not enabled
				 */
				final ServerCapabilities capabilities = ServerCapabilities.builder()
						.tools(true) // tool support with list changes notifications
						.build();

				final McpServer.SyncSpecification<?> serverSpec = McpServer.sync(transportProvider)
						.serverInfo(SERVER_NAME, SERVER_VERSION)
						.capabilities(capabilities)
						.jsonMapper(_jsonMapper)
						.jsonSchemaValidator(NO_OP_SCHEMA_VALIDATOR)
						.validateToolInputs(false);

				for (final MCPServerIntegration.MCPTool tool : MCPServerIntegration.getAllTools().values()) {
					serverSpec.tools(createToolSpecification(tool));
				}

				_mcpServer = serverSpec.build();

				_httpServer = createHttpServer(transportProvider);
				_httpServer.start();

				StatusUtil.logInfo("[MCP Server] MCP Server started at " + getServerUrl()); //$NON-NLS-1$

			} catch (final Throwable e) {

				StatusUtil.log("[MCP Server] Error starting MCP server at " + getServerUrl(), e); //$NON-NLS-1$

				closeServers();

				return false;
			}
		}

		fireStateChanged();

		return true;
	}

	/**
	 * Stop the MCP server gracefully
	 *
	 * @return true if server stopped successfully, false otherwise
	 */
	public boolean stopServer() {

		synchronized (_lockObject) {

			if (_mcpServer == null) {
				return true;
			}

			closeServers();

			StatusUtil.logInfo("[MCP Server] MCP Server stopped"); //$NON-NLS-1$
		}

		fireStateChanged();

		return true;
	}

	/**
	 * Restart the MCP server
	 *
	 * @return true if restart was successful, false otherwise
	 */
	public boolean restartServer() {

		synchronized (_lockObject) {

			return stopServer() && startServer();
		}
	}

	/**
	 * Check if the MCP server is currently running
	 *
	 * @return true if server is running, false otherwise
	 */
	public boolean isServerRunning() {

		synchronized (_lockObject) {
			return _mcpServer != null;
		}
	}

	/**
	 * Get the MCP server instance (for direct access if needed)
	 *
	 * @return the {@link McpSyncServer} or <code>null</code> when the server is not running
	 */
	public McpSyncServer getMcpServer() {

		synchronized (_lockObject) {
			return _mcpServer;
		}
	}

	/**
	 * Register a tool with the running server, the tool definition (with its input schema) is
	 * taken from {@link MCPServerIntegration#getTool(String)}. Tools which are registered before
	 * the server is started are added in {@link #startServer()}.
	 *
	 * @param toolName
	 *           the name of the tool
	 * @param toolDescription
	 *           the description of the tool, used when the tool is not defined in
	 *           {@link MCPServerIntegration}
	 * @return true if registration was successful, false otherwise
	 */
	public boolean registerResourceTool(final String toolName, final String toolDescription) {

		synchronized (_lockObject) {

			if (_mcpServer == null) {

				// the tool will be registered when the server is started
				return true;
			}

			try {

				MCPServerIntegration.MCPTool tool = MCPServerIntegration.getTool(toolName);
				if (tool == null) {
					tool = new MCPServerIntegration.MCPTool(toolName, toolDescription, "{\"type\":\"object\"}"); //$NON-NLS-1$
				}

				// replace an existing tool with the same name
				if (_mcpServer.listTools().stream().anyMatch(existingTool -> existingTool.name().equals(toolName))) {
					_mcpServer.removeTool(toolName);
				}

				// addTool() also sends a "tools list changed" notification to the clients
				_mcpServer.addTool(createToolSpecification(tool));

				return true;

			} catch (final Exception e) {

				StatusUtil.log("[MCP Server] Error registering tool: " + toolName, e); //$NON-NLS-1$

				return false;
			}
		}
	}

	public void addStateListener(final Runnable listener) {
		_stateListeners.addIfAbsent(listener);
	}

	public void removeStateListener(final Runnable listener) {
		_stateListeners.remove(listener);
	}

	private void fireStateChanged() {

		for (final Runnable listener : _stateListeners) {
			listener.run();
		}
	}

	/**
	 * Host the transport servlet in an embedded Jetty server which listens only on the loopback
	 * interface
	 */
	private Server createHttpServer(final HttpServletStreamableServerTransportProvider transportProvider) {

		final Server httpServer = new Server();

		final ServerConnector connector = new ServerConnector(httpServer);
		connector.setHost(SERVER_HOST);
		connector.setPort(SERVER_PORT);
		httpServer.addConnector(connector);

		final ServletContextHandler contextHandler = new ServletContextHandler();
		contextHandler.setContextPath("/"); //$NON-NLS-1$

		final ServletHolder servletHolder = new ServletHolder(transportProvider);
		servletHolder.setAsyncSupported(true); // required for the SSE streams

		contextHandler.addServlet(servletHolder, "/*"); //$NON-NLS-1$

		httpServer.setHandler(contextHandler);

		return httpServer;
	}

	/**
	 * Close the MCP and the HTTP server, errors are logged
	 */
	private void closeServers() {

		if (_mcpServer != null) {

			try {
				_mcpServer.closeGracefully();
			} catch (final Exception e) {
				StatusUtil.log("[MCP Server] Error closing MCP server", e); //$NON-NLS-1$
				_mcpServer.close();
			}

			_mcpServer = null;
		}

		if (_httpServer != null) {

			try {
				_httpServer.stop();
			} catch (final Exception e) {
				StatusUtil.log("[MCP Server] Error stopping HTTP server", e); //$NON-NLS-1$
			}

			_httpServer = null;
		}
	}

	private SyncToolSpecification createToolSpecification(final MCPServerIntegration.MCPTool mcpTool) {

		final Tool tool = Tool.builder(mcpTool.name, _jsonMapper, mcpTool.inputSchema)
				.description(mcpTool.description)
				.build();

		return SyncToolSpecification.builder()
				.tool(tool)
				.callHandler((exchange, request) -> callTool(mcpTool, request))
				.build();
	}

	/**
	 * Execute a tool call, the tool arguments are available with
	 * <code>request.arguments()</code>. Domain errors are returned with
	 * <code>isError(true)</code> and are not thrown, as recommended by the SDK.
	 */
	private CallToolResult callTool(final MCPServerIntegration.MCPTool mcpTool, final CallToolRequest request) {

		try {

			switch (mcpTool.name) {

			case MCPTool_TourWeather.TOOL_NAME:
				return CallToolResult.builder()
						.addTextContent(MCPTool_TourWeather.getTourWeather(_jsonMapper))
						.build();

			default:
				break;
			}

		} catch (final Exception e) {

			StatusUtil.log("[MCP Server] Error executing tool: " + mcpTool.name, e); //$NON-NLS-1$

			return CallToolResult.builder()
					.addTextContent("The tool \"" + mcpTool.name + "\" failed: " + e.getMessage()) //$NON-NLS-1$ //$NON-NLS-2$
					.isError(true)
					.build();
		}

		return CallToolResult.builder()
				.addTextContent("The tool \"" + mcpTool.name + "\" is not yet implemented in MyTourbook.") //$NON-NLS-1$ //$NON-NLS-2$
				.isError(true)
				.build();
	}
}
