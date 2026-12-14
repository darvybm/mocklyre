import { useState } from "react";
import { useTranslation } from "react-i18next";

import { Input } from "@/components/ui/Input";
import { Select } from "@/components/ui/Select";

/** Select values that are not collection names: a select cannot hold an empty one. */
const NONE = "__none__";
const NEW = "__new__";

/**
 * Which collection an endpoint is in: none, one that exists, or a new one typed below. A
 * collection exists while one endpoint has it, so a new name is all it takes to create it.
 */
export function CollectionField({
  id,
  value,
  onChange,
  collections,
}: {
  id?: string;
  value: string;
  onChange: (value: string) => void;
  /** Names of the project's collections. */
  collections: readonly string[];
}) {
  const { t } = useTranslation();
  const known = collections.includes(value.trim());
  // Typing a name that is new keeps the field open even when the name is still empty.
  const [typing, setTyping] = useState(value.trim() !== "" && !known);
  // Focus goes to the name only when the user just chose to type one.
  const [chose, setChose] = useState(false);
  const selected = typing ? NEW : value.trim() === "" ? NONE : value.trim();

  return (
    <div className="flex flex-col gap-2">
      <Select
        id={id}
        aria-label={t("endpoints.collections.label")}
        value={selected}
        onValueChange={(next) => {
          if (next === NEW) {
            setTyping(true);
            setChose(true);
            onChange("");
            return;
          }
          setTyping(false);
          onChange(next === NONE ? "" : next);
        }}
        options={[
          { value: NONE, label: t("endpoints.collections.none") },
          ...collections.map((name) => ({ value: name, label: name })),
          { value: NEW, label: t("endpoints.collections.new") },
        ]}
        className="rounded-xl"
      />
      {typing && (
        <Input
          value={value}
          onChange={(event) => onChange(event.target.value)}
          placeholder={t("endpoints.collections.namePlaceholder")}
          aria-label={t("endpoints.collections.name")}
          maxLength={100}
          autoComplete="off"
          // Only right after choosing "new": the user asked for the field.
          // oxlint-disable-next-line jsx-a11y/no-autofocus
          autoFocus={chose}
          className="h-10 rounded-xl"
        />
      )}
    </div>
  );
}
