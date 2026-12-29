import { EditorClient } from "../../../components/EditorClient";

export const dynamic = "force-dynamic";

export default async function ProjectPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  return <EditorClient projectId={id} />;
}
