import { AnchorHTMLAttributes, ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { consoleUrl } from '../console';

type Props = Omit<AnchorHTMLAttributes<HTMLAnchorElement>, 'href'> & {
  to: string;
  children: ReactNode;
};

/**
 * Uses normal router navigation on the console/localhost, but a real anchor on
 * the marketing domain so auth and dashboard links land on console.ternzer.com.
 */
export function ConsoleLink({ to, children, ...rest }: Props) {
  const href = consoleUrl(to);
  if (/^https?:\/\//i.test(href)) {
    return (
      <a href={href} {...rest}>
        {children}
      </a>
    );
  }
  return (
    <Link to={to} {...rest}>
      {children}
    </Link>
  );
}
