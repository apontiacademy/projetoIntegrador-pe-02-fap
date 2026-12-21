import { useId, useState } from "react";
import { Check, ChevronsUpDown } from "lucide-react";
import {
  Command,
  CommandEmpty,
  CommandInput,
  CommandItem,
  CommandList,
} from "@/components/ui/command";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";

type Props = {
  label: string;
  placeholder: string;
  value: string;
  disabled?: boolean;
  options: { name: string; status?: string }[];
  onSelect: (name: string) => void;
};
export function SourcePicker({ label, placeholder, value, disabled, options, onSelect }: Props) {
  const [open, setOpen] = useState(false);
  const id = useId();
  return (
    <div className="space-y-2">
      <label htmlFor={id} className="block text-sm font-medium">
        {label}
      </label>
      <Popover open={open && !disabled} onOpenChange={setOpen}>
        <PopoverTrigger asChild>
          <button
            type="button"
            id={id}
            aria-describedby={id + "-value"}
            disabled={disabled}
            className="tp-field flex items-center justify-between gap-3 pr-4 text-left disabled:opacity-60"
          >
            <span id={id + "-value"} className="min-w-0 wrap-anywhere">
              {value || placeholder}
            </span>
            <ChevronsUpDown size={16} className="shrink-0" aria-hidden />
          </button>
        </PopoverTrigger>
        <PopoverContent
          align="start"
          aria-label={label}
          className="w-[var(--radix-popover-trigger-width)] p-0"
        >
          <Command label={label}>
            <CommandInput
              className="min-h-11 text-base sm:text-sm"
              placeholder={placeholder}
              aria-label={placeholder}
            />
            <CommandList>
              <CommandEmpty>Nenhum resultado para esta busca.</CommandEmpty>
              {options.map((option) => (
                <CommandItem
                  key={option.name}
                  value={option.name}
                  disabled={Boolean(option.status)}
                  className="min-h-10 justify-between"
                  onSelect={() => {
                    onSelect(option.name);
                    setOpen(false);
                  }}
                >
                  <span className="min-w-0 wrap-anywhere">{option.name}</span>
                  {option.status ? (
                    <small>{option.status}</small>
                  ) : (
                    option.name === value && <Check size={16} aria-label="Selecionado" />
                  )}
                </CommandItem>
              ))}
            </CommandList>
          </Command>
        </PopoverContent>
      </Popover>
    </div>
  );
}
