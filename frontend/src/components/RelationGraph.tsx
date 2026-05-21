import { useEffect, useRef } from 'react';
import cytoscape from 'cytoscape';
import type { GameRelations } from '../lib/types';

interface RelationGraphProps {
  relations: GameRelations;
}

export function RelationGraph({ relations }: RelationGraphProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!containerRef.current) {
      return undefined;
    }

    const graph = cytoscape({
      container: containerRef.current,
      elements: [
        ...relations.nodes.map((node) => ({
          data: {
            id: node.id,
            label: node.label,
            type: node.type,
          },
        })),
        ...relations.edges.map((edge, index) => ({
          data: {
            id: `edge-${index}`,
            source: edge.source,
            target: edge.target,
            label: edge.type,
          },
        })),
      ],
      style: [
        {
          selector: 'node',
          style: {
            'background-color': '#2563eb',
            color: '#0f172a',
            label: 'data(label)',
            'font-size': '11px',
            'text-wrap': 'wrap',
            'text-max-width': '92px',
            'text-valign': 'bottom',
            'text-margin-y': 8,
            width: '34px',
            height: '34px',
          },
        },
        {
          selector: 'node[type = "Game"]',
          style: {
            'background-color': '#0f172a',
            width: '48px',
            height: '48px',
            color: '#0f172a',
            'font-weight': 'bold',
          },
        },
        {
          selector: 'node[type = "Company"]',
          style: {
            'background-color': '#16a34a',
          },
        },
        {
          selector: 'edge',
          style: {
            width: '1.5px',
            'line-color': '#94a3b8',
            'target-arrow-color': '#94a3b8',
            'target-arrow-shape': 'triangle',
            'curve-style': 'bezier',
          },
        },
      ],
      layout: {
        name: 'cose',
        animate: false,
        padding: 24,
        nodeRepulsion: 9000,
      },
      wheelSensitivity: 0.2,
    });

    return () => graph.destroy();
  }, [relations]);

  return <div className="relation-graph" ref={containerRef} aria-label="게임 관계 그래프" />;
}
