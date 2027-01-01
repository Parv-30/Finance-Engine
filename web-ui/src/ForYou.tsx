import type { Scheme } from './api.ts';
import { ForYouScreen } from './forYou/ForYouScreen.tsx';

export function ForYou({ onOpenFund }: { onOpenFund: (fund: Scheme) => void }) {
  return <ForYouScreen onOpenFund={onOpenFund} />;
}
