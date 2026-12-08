import * as Dialog from '@radix-ui/react-dialog';
import type { ReactNode } from 'react';
import { IconCross } from './icons';

/** Painel lateral de detalhe. Radix cuida do foco, do Esc e do bloqueio de rolagem. */
export function Drawer({
  open,
  onClose,
  title,
  description,
  children,
}: {
  open: boolean;
  onClose: () => void;
  title: string;
  description?: ReactNode;
  children: ReactNode;
}) {
  return (
    <Dialog.Root open={open} onOpenChange={(next) => (next ? undefined : onClose())}>
      <Dialog.Portal>
        <Dialog.Overlay className="drawer-overlay fixed inset-0 z-40 bg-ink/30" />
        <Dialog.Content className="drawer-panel fixed inset-y-0 right-0 z-50 flex w-full max-w-xl flex-col border-l border-rule bg-surface focus:outline-none">
          <div className="flex items-start justify-between gap-4 border-b border-rule px-6 py-4">
            <div className="min-w-0">
              <Dialog.Title className="text-lg font-semibold text-ink">{title}</Dialog.Title>
              {description ? (
                <Dialog.Description className="mt-0.5 text-sm text-muted">{description}</Dialog.Description>
              ) : (
                <Dialog.Description className="sr-only">Detalhes do registro selecionado</Dialog.Description>
              )}
            </div>
            <Dialog.Close
              className="rounded-md p-1.5 text-muted hover:bg-paper hover:text-ink"
              aria-label="Fechar painel"
            >
              <IconCross />
            </Dialog.Close>
          </div>
          <div className="min-h-0 flex-1 overflow-y-auto px-6 py-5">{children}</div>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
