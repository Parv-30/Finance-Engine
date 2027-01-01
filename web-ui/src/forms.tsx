import { useState, type FormEvent, type ReactNode } from 'react';
import { addSip, addTransaction, updateSip, updateTransaction, type Scheme, type Sip, type Transaction } from './api.ts';
import { FundPicker } from './FundPicker.tsx';
import { changeBody, entryBody, formatUnits, localDate, sipBody, sipChangeBody, type Checked } from './portfolio.ts';
import { halfTypedDate } from './saving.ts';
import { useSend } from './usePortfolio.ts';

interface FormProps {
  onSaved: () => void;
  onCancel: () => void;
}

interface ShellProps extends FormProps {
  title: string;
  check: () => Checked;
  save: (body: object) => Promise<unknown>;
  children: ReactNode;
  saveLabel?: string;
  /** True if sending again cannot add anything twice. */
  resendable?: boolean;
}

export function Shell({ title, check, save, children, saveLabel = 'Save', resendable, onSaved, onCancel }: ShellProps) {
  const { sending, blocked, problem, setProblem, send } = useSend(onSaved, resendable);
  const submit = (event: FormEvent) => {
    event.preventDefault();
    const half = halfTypedDate(Array.from((event.currentTarget as HTMLFormElement).elements) as HTMLInputElement[]);
    const checked: Checked = half ? { problem: half } : check();
    if (checked.body) {
      send(() => save(checked.body));
    } else {
      setProblem(checked.problem!);
    }
  };

  return (
    <form className="card" aria-label={title} onSubmit={submit} noValidate>
      <h2>{title}</h2>
      {children}
      <div className="actions">
        <button type="submit" className="act fill" disabled={blocked}>
          {sending ? 'Saving\u2026' : saveLabel}
        </button>
        <button type="button" className="act" disabled={sending} onClick={onCancel}>
          Cancel
        </button>
      </div>
      {problem && <p role="alert">{problem}</p>}
    </form>
  );
}

interface FieldProps {
  label: string;
  value: string;
  onChange: (value: string) => void;
  type?: 'text' | 'date';
  hint?: string;
  max?: string;
}

function Field({ label, value, onChange, type = 'text', hint, max }: FieldProps) {
  return (
    <label className="field">
      <span className="lab">{label}</span>
      <input
        type={type}
        data-label={label}
        inputMode={type === 'text' ? 'decimal' : undefined}
        autoComplete="off"
        max={max}
        value={value}
        onChange={(event) => onChange(event.target.value)}
      />
      {hint && <span className="lab">{hint}</span>}
    </label>
  );
}

export function NewSipForm(props: FormProps) {
  // One for as long as the form is open, however often it is sent.
  const [key] = useState(() => crypto.randomUUID());
  const [fund, setFund] = useState<Scheme | null>(null);
  const [amount, setAmount] = useState('');
  const [day, setDay] = useState('');
  const [startDate, setStartDate] = useState('');
  const [endDate, setEndDate] = useState('');
  const check = () => sipBody({ schemeCode: fund?.schemeCode ?? null, amount, day, startDate, endDate });

  return (
    <Shell title="Add SIP" check={check} save={(body) => addSip(body, key)} resendable {...props}>
      <FundPicker fund={fund} onPick={setFund} />
      <Field label="Amount each month (rupees)" value={amount} onChange={setAmount} />
      <Field
        label="Day of the month it is paid"
        value={day}
        onChange={setDay}
        hint="1 to 31. A shorter month uses its last day."
      />
      <Field label="Start date" type="date" value={startDate} onChange={setStartDate} />
      <Field label="End date (leave empty if it is still running)" type="date" value={endDate} onChange={setEndDate} />
      <p className="lab">Instalments that have already fallen due are added for you.</p>
    </Shell>
  );
}

export function EditSipForm({ sip, ...props }: FormProps & { sip: Sip }) {
  const [amount, setAmount] = useState(sip.amount);
  const [endDate, setEndDate] = useState(sip.endDate ?? '');

  return (
    <Shell
      title="Change SIP"
      check={() => sipChangeBody({ amount, endDate })}
      save={(body) => updateSip(sip.id, body)}
      {...props}
    >
      <p className="lab">A change applies from today. Earlier instalments stay as they are.</p>
      <Field label="Amount each month (rupees)" value={amount} onChange={setAmount} />
      <Field label="End date (leave empty if it is still running)" type="date" value={endDate} onChange={setEndDate} />
    </Shell>
  );
}

export function NewEntryForm(props: FormProps) {
  const [key] = useState(() => crypto.randomUUID());
  const [fund, setFund] = useState<Scheme | null>(null);
  const [kind, setKind] = useState<'BUY' | 'SELL'>('BUY');
  const [tradeDate, setTradeDate] = useState('');
  const [amount, setAmount] = useState('');
  const [units, setUnits] = useState('');
  const buying = kind === 'BUY';
  const check = () => entryBody({ schemeCode: fund?.schemeCode ?? null, kind, tradeDate, amount, units });

  return (
    <Shell title="Add one-time entry" check={check} save={(body) => addTransaction(body, key)} resendable {...props}>
      <FundPicker fund={fund} onPick={setFund} />
      <fieldset className="field">
        <legend className="lab">What happened?</legend>
        <label className="choice">
          <input type="radio" name="kind" checked={buying} onChange={() => setKind('BUY')} /> I put money in
        </label>
        <label className="choice">
          <input type="radio" name="kind" checked={!buying} onChange={() => setKind('SELL')} /> I took money out
        </label>
      </fieldset>
      <Field label="Date" type="date" max={localDate(new Date())} value={tradeDate} onChange={setTradeDate} />
      <Field label={buying ? 'Amount paid (rupees)' : 'Amount received (rupees)'} value={amount} onChange={setAmount} />
      <Field
        label={buying ? 'Units (optional)' : 'Units sold'}
        value={units}
        onChange={setUnits}
        hint={buying ? 'Leave empty to work them out from the price.' : 'As your statement shows them.'}
      />
    </Shell>
  );
}

export function EditEntryForm({ row, ...props }: FormProps & { row: Transaction }) {
  const [tradeDate, setTradeDate] = useState(row.tradeDate);
  const [amount, setAmount] = useState(row.amount);
  const [units, setUnits] = useState(row.unitsSource === 'ENTERED' ? (row.units ?? '') : '');

  return (
    <Shell
      title="Change entry"
      check={() => changeBody(row, { tradeDate, amount, units })}
      save={(body) => updateTransaction(row.id, body)}
      {...props}
    >
      <Field
        label="Units from your statement"
        value={units}
        onChange={setUnits}
        hint={
          row.unitsSource === 'NAV' && row.units
            ? `Leave empty to keep ${formatUnits(row.units)} units, worked out from the price.`
            : 'Units you enter are kept exactly and never worked out again.'
        }
      />
      <Field label="Date" type="date" max={localDate(new Date())} value={tradeDate} onChange={setTradeDate} />
      <Field
        label={row.kind === 'BUY' ? 'Amount paid (rupees)' : 'Amount received (rupees)'}
        value={amount}
        onChange={setAmount}
      />
    </Shell>
  );
}
