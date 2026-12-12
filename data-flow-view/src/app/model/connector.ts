export interface ConnectorInstance {
  name: string;
  type: string;
}

export interface ConnectorCatalog {
  dataSources: string[];
  mqInstances: ConnectorInstance[];
  sinks: string[];
  resolvers: string[];
}
