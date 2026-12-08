import { Link } from 'react-router';
import { PageHeader } from '../components/ui';

export function NotFoundPage() {
  return (
    <>
      <PageHeader title="Página não encontrada" description="O endereço não corresponde a nenhuma tela do Fiscal Audit." />
      <Link to="/" className="mt-6 inline-block text-brand hover:underline">Voltar ao painel</Link>
    </>
  );
}
