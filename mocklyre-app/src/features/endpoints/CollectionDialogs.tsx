import { useId, useState } from "react";
import { useTranslation } from "react-i18next";

import { Button } from "@/components/ui/Button";
import { DialogClose, DialogContent } from "@/components/ui/Dialog";
import { Field } from "@/components/ui/Field";
import { Input } from "@/components/ui/Input";
import { toast } from "@/components/ui/toast";

import { useMoveToCollection, useRenameCollection, type EndpointSummary } from "./api";
import { CollectionField } from "./CollectionField";

/** Moves one endpoint into a collection, a new one, or out of any. */
export function MoveToCollectionDialog({
  projectId,
  endpoint,
  collections,
  onDone,
}: {
  projectId: string;
  endpoint: EndpointSummary;
  collections: readonly string[];
  onDone: () => void;
}) {
  const { t } = useTranslation();
  const id = useId();
  const move = useMoveToCollection(projectId);
  const [value, setValue] = useState(endpoint.collection ?? "");
  const target = value.trim().replaceAll(/\s+/g, " ");

  const submit = () =>
    move.mutate(
      { id: endpoint.id, collection: target || null },
      {
        onSuccess: () => {
          toast.success(
            target
              ? t("endpoints.collections.moved", { name: target })
              : t("endpoints.collections.movedOut"),
          );
          onDone();
        },
        onError: () => toast.error(t("endpoints.collections.failed")),
      },
    );

  return (
    <DialogContent
      title={t("endpoints.collections.moveTitle")}
      description={t("endpoints.collections.moveDescription", {
        endpoint: `${endpoint.method} ${endpoint.pathTemplate}`,
      })}
      footer={
        <>
          <DialogClose asChild>
            <Button variant="secondary">{t("common.cancel")}</Button>
          </DialogClose>
          <Button
            onClick={submit}
            disabled={move.isPending || target === (endpoint.collection ?? "")}
          >
            {t("endpoints.collections.move")}
          </Button>
        </>
      }
    >
      <form
        onSubmit={(event) => {
          event.preventDefault();
          submit();
        }}
      >
        <Field label={t("endpoints.collections.label")}>
          {() => (
            <CollectionField id={id} value={value} onChange={setValue} collections={collections} />
          )}
        </Field>
      </form>
    </DialogContent>
  );
}

/** Renames a collection; into the name of another one, both become one. */
export function RenameCollectionDialog({
  projectId,
  name,
  collections,
  onDone,
}: {
  projectId: string;
  name: string;
  collections: readonly string[];
  onDone: () => void;
}) {
  const { t } = useTranslation();
  const rename = useRenameCollection(projectId);
  const [value, setValue] = useState(name);
  const target = value.trim().replaceAll(/\s+/g, " ");
  const joins = target !== name && collections.includes(target);

  const submit = () => {
    if (!target || target === name) return;
    rename.mutate(
      { name, newName: target },
      {
        onSuccess: () => {
          toast.success(t("endpoints.collections.renamed", { name: target }));
          onDone();
        },
        onError: () => toast.error(t("endpoints.collections.failed")),
      },
    );
  };

  return (
    <DialogContent
      title={t("endpoints.collections.renameTitle")}
      footer={
        <>
          <DialogClose asChild>
            <Button variant="secondary">{t("common.cancel")}</Button>
          </DialogClose>
          <Button onClick={submit} disabled={rename.isPending || !target || target === name}>
            {joins ? t("endpoints.collections.join") : t("endpoints.collections.rename")}
          </Button>
        </>
      }
    >
      <form
        onSubmit={(event) => {
          event.preventDefault();
          submit();
        }}
      >
        <Field
          label={t("endpoints.collections.name")}
          hint={joins ? t("endpoints.collections.joinHint", { name: target }) : undefined}
        >
          {(control) => (
            <Input
              {...control}
              value={value}
              onChange={(event) => setValue(event.target.value)}
              maxLength={100}
              autoComplete="off"
              className="h-10 rounded-xl"
            />
          )}
        </Field>
      </form>
    </DialogContent>
  );
}
