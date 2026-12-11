/*******************************************************************************
 * Copyright (C) 2005, 2026 Wolfgang Schramm and Contributors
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

import java.util.Map;

import net.tourbook.Messages;
import net.tourbook.application.TourbookPlugin;
import net.tourbook.common.UI;
import net.tourbook.tour.TourLogManager;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.commands.ICommandService;
import org.eclipse.ui.commands.IElementUpdater;
import org.eclipse.ui.handlers.HandlerUtil;
import org.eclipse.ui.menus.UIElement;

/**
 * Starts the MCP server when it is stopped, otherwise stops it. The toolbar icon shows if the
 * server is running or stopped.
 */
public class ActionHandler_MCPServer extends AbstractHandler implements IElementUpdater {

   private static final String COMMAND_ID     = "command.net.tourbook.importdata.MCPServer"; //$NON-NLS-1$
   private static final String DIALOG_TITLE   = "MCP Server";                                //$NON-NLS-1$

   private static final String ICON_RUNNING   = "mcp-server-running.svg";                    //$NON-NLS-1$
   private static final String ICON_STOPPED   = "mcp-server.svg";                            //$NON-NLS-1$

   private final Runnable      _stateListener = this::refreshElements;

   public ActionHandler_MCPServer() {

      MCPServerManager.getInstance().addStateListener(_stateListener);
   }

   @Override
   public void dispose() {

      MCPServerManager.getInstance().removeStateListener(_stateListener);

      super.dispose();
   }

   @Override
   public Object execute(final ExecutionEvent execEvent) throws ExecutionException {

      final MCPServerManager mcpManager = MCPServerManager.getInstance();
      final var shell = HandlerUtil.getActiveShell(execEvent);

      if (mcpManager.isServerRunning()) {

         if (mcpManager.stopServer()) {

            Display.getDefault().asyncExec(() -> TourLogManager.log_INFO(Messages.Log_MCPServer_Stopped));

            UI.openNotificationPopup(
                  Messages.Dialog_MCPServer_Title,
                  TourbookPlugin.getImageDescriptor(ICON_STOPPED),
                  Messages.Log_MCPServer_Stopped);

         } else {

            MessageDialog.openError(shell, DIALOG_TITLE, "The MCP server could not be stopped."); //$NON-NLS-1$
         }

      } else {

         if (mcpManager.initializeServer() && mcpManager.startServer()) {

            final String startedMessage = NLS.bind(Messages.Log_MCPServer_Started, MCPServerManager.getServerUrl());

            Display.getDefault().asyncExec(() -> TourLogManager.log_INFO(startedMessage));

            UI.openNotificationPopup(
                  Messages.Dialog_MCPServer_Title,
                  TourbookPlugin.getImageDescriptor(ICON_RUNNING),
                  startedMessage);

         } else {

            MessageDialog.openError(shell, DIALOG_TITLE, "The MCP server could not be started, see the error log for details."); //$NON-NLS-1$
         }
      }

      return null;
   }

   /**
    * Update the toolbar icon, the server state can be changed in any thread
    */
   private void refreshElements() {

      if (PlatformUI.isWorkbenchRunning() == false) {
         return;
      }

      Display.getDefault().asyncExec(() -> {

         if (PlatformUI.isWorkbenchRunning() == false) {
            return;
         }

         final ICommandService commandService = PlatformUI.getWorkbench().getService(ICommandService.class);
         if (commandService != null) {
            commandService.refreshElements(COMMAND_ID, null);
         }
      });
   }

   @SuppressWarnings("rawtypes")
   @Override
   public void updateElement(final UIElement uiElement, final Map parameters) {

      final boolean isRunning = MCPServerManager.getInstance().isServerRunning();

      uiElement.setIcon(TourbookPlugin.getImageDescriptor(isRunning ? ICON_RUNNING : ICON_STOPPED));
      uiElement.setTooltip(isRunning
            ? "MCP server is running, click to stop it" //$NON-NLS-1$
            : "MCP server is stopped, click to start it"); //$NON-NLS-1$
   }
}
