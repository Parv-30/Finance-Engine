import type { Scheme } from '../api.ts';
import type { InterestItem } from '../interestsApi.ts';

/** The name, as the way to the company or the fund. */
export function ItemName({ item, onOpenFund }: { item: InterestItem; onOpenFund?: (fund: Scheme) => void }) {
  if (item.type === 'COMPANY') {
    return <a href={`#/companies/${encodeURIComponent(item.id)}`}>{item.name}</a>;
  }
  const open = () => onOpenFund?.({ schemeCode: Number(item.id), name: item.name, plan: null, option: null, isinGrowth: null });
  return (
    <a href="#/funds" onClick={open}>
      {item.name}
    </a>
  );
}
