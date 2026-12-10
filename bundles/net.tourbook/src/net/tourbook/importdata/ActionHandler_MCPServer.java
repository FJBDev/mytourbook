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

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.ui.handlers.HandlerUtil;

/**
 * Starts the MCP server when it is stopped, otherwise stops it
 */
public class ActionHandler_MCPServer extends AbstractHandler {

   private static final String DIALOG_TITLE = "MCP Server"; //$NON-NLS-1$

   @Override
   public Object execute(final ExecutionEvent execEvent) throws ExecutionException {

      final MCPServerManager mcpManager = MCPServerManager.getInstance();
      final var shell = HandlerUtil.getActiveShell(execEvent);

      if (mcpManager.isServerRunning()) {

         if (MessageDialog.openQuestion(shell, DIALOG_TITLE, "The MCP server is running.\n\nDo you want to stop it?")) { //$NON-NLS-1$

            if (mcpManager.stopServer()) {
               MessageDialog.openInformation(shell, DIALOG_TITLE, "The MCP server is stopped."); //$NON-NLS-1$
            } else {
               MessageDialog.openError(shell, DIALOG_TITLE, "The MCP server could not be stopped."); //$NON-NLS-1$
            }
         }

      } else {

         // the executor is shut down when the server is stopped, so it must be initialized again
         if (mcpManager.initializeServer() && mcpManager.startServer()) {
            MessageDialog.openInformation(shell, DIALOG_TITLE, "The MCP server is starting."); //$NON-NLS-1$
         } else {
            MessageDialog.openError(shell, DIALOG_TITLE, "The MCP server could not be started, see the error log for details."); //$NON-NLS-1$
         }
      }

      return null;
   }
}
