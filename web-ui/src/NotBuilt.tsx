export function NotBuilt({ name, question }: { name: string; question: string }) {
  return (
    <>
      <h1>{name}</h1>
      <p className="lab">{question}</p>
      <div className="card">
        <p>This place is not built yet.</p>
        <a href="#/funds">Look up a fund&rsquo;s price &rarr;</a>
      </div>
    </>
  );
}
